extends Node3D
## Private runtime from a detached editor graph. Does not write any project files.

const Graph = preload("scene_graph.gd")
const Renderer = preload("editor_scene_renderer.gd")
const Demo = preload("demo_3d.tscn")
const BlockProgram = preload("scene_block_program.gd")
const ModelLoader = preload("glb_static_model_loader.gd")
const DIRECTIONS := {
	"north": Vector3.FORWARD, "east": Vector3.RIGHT,
	"south": Vector3.BACK, "west": Vector3.LEFT,
}

var actor: Node3D
var renderer = Renderer.new()
var solid_count := 0
var loaded := false
var last_error := ""
var _state := {}
var _has_goal := false
var _defined_program := {}
var _program = BlockProgram.new()
var _program_active := false
var _solid_states := {}
var _prepared_models: Node3D

## Default to the saved document program. Explicit override remains useful for
## authored runtime tests; null means use the document and {} disables blocks.
func configure(document: Dictionary, typed_program: Variant = null, asset_resolver: Callable = Callable()) -> bool:
	last_error = ""
	if is_inside_tree():
		return _reject("O teste já está em execução.")
	var validator := Graph.new()
	if not validator.load_snapshot(document):
		return _reject("Documento da cena 3D inválido.")
	var state := validator.snapshot()
	if typed_program != null:
		var ids := {}
		for item: Dictionary in state.objects:
			ids[item.id] = true
		var block_validator := BlockProgram.new()
		if not block_validator.validate_schema(typed_program, func(id: int) -> bool: return ids.has(id)):
			return _reject(block_validator.last_error)

	var models := {}
	for item: Dictionary in state.objects:
		if item.shape == "model":
			models[item.asset_id] = item.id
	var prepared := _stage_models(state.objects, models, asset_resolver) if not models.is_empty() else {}
	if not models.is_empty() and prepared.is_empty():
		return false

	# Activate the staged geometry only after all assets and blocks pass.
	if is_instance_valid(_prepared_models):
		_prepared_models.free()
	_prepared_models = null
	renderer = Renderer.new()
	if not prepared.is_empty():
		_prepared_models = prepared.world
		renderer = prepared.renderer
		add_child(_prepared_models)
	_state = state
	_defined_program = state.get("program", {}) if typed_program == null else typed_program.duplicate(true)
	return true

func _reject(message: String) -> bool:
	last_error = message
	return false

func _stage_models(records: Array, models: Dictionary, source: Callable) -> Dictionary:
	if not source.is_valid():
		_reject("O teste precisa dos arquivos GLB do projeto.")
		return {}
	if models.size() > Renderer.MAX_DISTINCT_MODELS:
		_reject("A cena excede o limite de arquivos GLB para jogar.")
		return {}

	# Verify and keep bytes only during preparation. The live runtime owns
	# imported nodes/resources, never an open file or an external asset callback.
	var assets := {}
	var source_bytes := 0
	for digest: String in models:
		var id: int = models[digest]
		var data: Variant = source.call(digest)
		if not data is PackedByteArray or data.is_empty():
			_reject("Objeto #%d: arquivo GLB não encontrado no projeto." % id)
			return {}
		if data.size() > ModelLoader.MAX_FILE or source_bytes + data.size() > Renderer.MAX_MODEL_SOURCE_BYTES:
			_reject("Objeto #%d: arquivos GLB excedem o tamanho de teste." % id)
			return {}
		source_bytes += data.size()
		assets[digest] = data

	var staged := Renderer.new()
	var world := Node3D.new()
	world.name = "PreparedModels"
	var loaded_assets := {}
	staged.set_asset_resolver(func(digest: String) -> PackedByteArray:
		loaded_assets[digest] = true
		return assets.get(digest, PackedByteArray()))
	staged.rebuild(world, records)
	staged.set_asset_resolver(Callable())
	var errors := staged.model_load_errors()
	if not errors.is_empty():
		var id: int = errors.keys()[0]
		_reject("Objeto #%d: %s" % [id, errors[id]])
		world.free()
		return {}

	# Hidden assets are still project dependencies. Validate them once, then
	# discard their geometry because the runtime will render only visible nodes.
	var hidden := ModelLoader.new()
	for digest: String in assets:
		if loaded_assets.has(digest):
			continue
		var checked := hidden.instantiate(assets[digest], digest)
		if checked == null:
			_reject("Objeto #%d: %s" % [models[digest], hidden.last_error])
			world.free()
			return {}
		checked.free()
	return {"world": world, "renderer": staged}

func _ready() -> void:
	if _state.is_empty():
		return
	actor = Demo.instantiate()
	for name in ["CubeA", "CubeB", "Platform", "Ramp"]:
		var fixture := actor.get_node(name)
		actor.remove_child(fixture)
		fixture.free()
	_has_goal = _state.goal != null
	actor.fixture_play = false
	actor.playtest_has_goal = _has_goal
	var control_program: Array[Dictionary] = [{"event":"physics","op":"move","value":4.5},
		{"event":"physics","op":"jump","value":6.7},
		{"event":"portal","op":"finish","value":0}]
	actor.blocks = control_program
	if _has_goal:
		var xyz: Array = _state.goal
		actor.get_node("Portal").position = Vector3(xyz[0], xyz[1] + 0.94, xyz[2])
	add_child(actor)
	if _prepared_models == null:
		renderer.rebuild(self, _state.objects)
	for record: Dictionary in _state.objects:
		_create_solid(record)
	actor.restarted.connect(_on_restart)
	actor.completed.connect(_on_goal)
	loaded = true
	_on_restart()

func _physics_process(_delta: float) -> void:
	if _program_active and not actor.finished:
		if not _program.run_event("update"):
			_program_active = false
			actor.show_program_message("Blocos pausados: " + _program.last_error)
		else:
			_sync_solid_positions()

func _create_solid(record: Dictionary) -> void:
	var obj: Node3D = renderer.get_node(record.id)
	# Importing static graphics does not create an unreviewed collision hull.
	if obj == null or not obj.is_visible_in_tree() or record.shape in ["group", "model"]:
		return
	var visual := obj.get_node_or_null("Shape") as MeshInstance3D
	if visual == null:
		return
	var hull := visual.mesh.create_convex_shape()
	if hull == null:
		return
	var points := hull.points
	var relative := global_transform.affine_inverse() * visual.global_transform
	if not relative.is_finite():
		return
	for i in range(points.size()):
		var point := relative * points[i]
		if not point.is_finite():
			return
		points[i] = point
	var shape := ConvexPolygonShape3D.new()
	shape.points = points
	var solid := StaticBody3D.new()
	var collider := CollisionShape3D.new()
	collider.shape = shape
	solid.add_child(collider)
	add_child(solid)
	_solid_states[record.id] = {"body": solid, "original": obj.global_position}
	solid_count += 1

func _sync_solid_positions() -> void:
	for id: int in _solid_states:
		var entry: Dictionary = _solid_states[id]
		var obj: Node3D = renderer.get_node(id)
		if obj == null:
			continue
		var delta: Vector3 = obj.global_position - entry.original
		if not delta.is_finite():
			continue
		var moved: Vector3 = global_basis.inverse() * delta
		var body: StaticBody3D = entry.body
		if not body.position.is_equal_approx(moved):
			body.position = moved

func _on_restart() -> void:
	for record: Dictionary in _state.objects:
		var obj: Node3D = renderer.get_node(record.id)
		if obj != null:
			obj.position = Vector3(record.position[0], record.position[1], record.position[2])
	_program_active = not _defined_program.is_empty() and _program.configure(_defined_program, renderer.get_node)
	_execute("start")
	if _program_active and not _program.run_event("start"):
		_program_active = false
	if not _defined_program.is_empty() and not _program_active:
		actor.show_program_message("Blocos pausados: " + _program.last_error)
	_sync_solid_positions()

func _on_goal() -> void:
	_execute("goal")

func _execute(key: String) -> void:
	for block: Dictionary in _state.scripts.get(key, []):
		match block.op:
			"move":
				var motion: Vector3 = DIRECTIONS[block.arg]
				if not actor.player.test_move(actor.player.global_transform, motion):
					actor.player.global_position += motion
			"message":
				actor.show_program_message(block.arg)
			"win":
				actor.finish_from_block()
				break
