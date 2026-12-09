extends Node3D
## Private runtime from a detached editor graph. Does not write any project files.

signal scene_switch_requested(destination: int, event: String)
signal scene_restarted

const Graph = preload("scene_graph.gd")
const Renderer = preload("editor_scene_renderer.gd")
const Demo = preload("demo_3d.tscn")
const BlockProgram = preload("scene_block_program.gd")
const ModelLoader = preload("glb_static_model_loader.gd")
const CharacterLoader = preload("glb_character_loader.gd")
const HudOverlay = preload("scene_hud_overlay.gd")
const MAX_TRIGGER_TRANSITIONS := 16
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
var _dynamic_boxes := {}
var _prepared_models: Node3D
var _character_visual: Node3D
var _character_loader := CharacterLoader.new()
var _character_id := 0
var _joystick_id := 0
var _button_id := 0
var _joystick_frame := Vector2.ZERO
var _button_frame := false
var _hud_targets: Dictionary = {}
var _hud_overlay: CanvasLayer
var _hud_images: Dictionary = {}
var _trigger_area: Area3D
var _trigger_anchor: Node3D
var _trigger_events: Array[String] = []
var _camera_start_id := 0
var _active_camera_id := 0
var _camera_records: Dictionary = {}
var _camera_target_shapes: Dictionary = {}
var _camera_targets: Dictionary = {}

## Default to the saved document program. Explicit override remains useful for
## authored runtime tests; null means use the document and {} disables blocks.
func configure(document: Dictionary, typed_program: Variant = null, asset_resolver: Callable = Callable(),
		image_source: Callable = Callable(), character_model_source: Callable = Callable()) -> bool:
	last_error = ""
	if is_inside_tree():
		return _reject("O teste já está em execução.")
	var validator := Graph.new()
	if not validator.load_snapshot(document):
		return _reject("Documento da cena 3D inválido.")
	if typed_program != null and not validator.set_program(typed_program):
		return _reject("Programa de blocos da cena inválido.")
	var state := validator.snapshot()

	var images := _stage_images(state.objects, image_source)
	if not last_error.is_empty():
		return false

	var character := _stage_character(state.objects, character_model_source)
	if not last_error.is_empty():
		return false

	var models := {}
	for item: Dictionary in state.objects:
		if item.shape == "model":
			models[item.asset_id] = item.id
	var prepared := _stage_models(state.objects, models, asset_resolver, images) if not models.is_empty() else {}
	if not models.is_empty() and prepared.is_empty():
		if not character.is_empty():
			character.visual.free()
		return false

	# Activate the staged geometry only after all assets and blocks pass.
	if is_instance_valid(_prepared_models):
		_prepared_models.free()
	_prepared_models = null
	renderer = Renderer.new()
	renderer.set_editor_markers(false)
	renderer.set_surface_textures(images)
	if not prepared.is_empty():
		_prepared_models = prepared.world
		renderer = prepared.renderer
		add_child(_prepared_models)
	if is_instance_valid(_character_visual):
		_character_visual.free()
	_character_visual = null
	if not character.is_empty():
		_character_visual = character.visual
		# Own the staged visual even if the candidate is freed before _ready.
		add_child(_character_visual)
	_hud_images = images
	_state = state
	_defined_program = state.get("program", {})
	return true

func _reject(message: String) -> bool:
	last_error = message
	return false

func _stage_character(records: Array, source: Callable) -> Dictionary:
	for item: Dictionary in records:
		if item.shape != "character" or not item.has("character_visual"):
			continue
		var binding: Dictionary = item.character_visual
		var data: Variant = source.call(binding.asset_id) if source.is_valid() else null
		if not data is PackedByteArray or data.is_empty():
			_reject("Personagem #%d: boneco GLB não encontrado no projeto." % item.id)
			return {}
		var visual := _character_loader.instantiate(data, binding.asset_id)
		if visual == null:
			_reject("Personagem #%d: %s" % [item.id, _character_loader.last_error])
			return {}
		if not item.active or not item.visible:
			visual.free()
			return {}
		visual.name = "CharacterVisual"
		return {"visual": visual}
	return {}

func _stage_images(records: Array, source: Callable) -> Dictionary:
	var textures: Dictionary = {}
	var formats: Dictionary = {}
	var remaining := 8 * 1024 * 1024
	for item: Dictionary in records:
		var style: Dictionary = item.get("surface_texture", item.get("hud_image", {}))
		if style.is_empty():
			continue
		var kind := "Textura" if item.has("surface_texture") else "Imagem HUD"
		var id: String = style.asset_id
		var format: String = style.format
		if formats.has(id):
			if formats[id] != format:
				_reject("Objeto #%d: formato divergente (%s)." % [item.id, kind])
				return {}
			continue
		var data: Variant = source.call(id, format) if source.is_valid() and textures.size() < 64 and remaining > 0 else null
		var decoded: Image
		if data is PackedByteArray:
			decoded = HudOverlay.decode_image(data, id, format, remaining)
		if decoded == null:
			_reject("Objeto #%d: %s inválida, ausente ou acima do limite." % [item.id, kind])
			return {}
		remaining -= decoded.get_width() * decoded.get_height()
		textures[id] = ImageTexture.create_from_image(decoded)
		formats[id] = format
	return textures

func _stage_models(records: Array, models: Dictionary, source: Callable, images: Dictionary) -> Dictionary:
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
	staged.set_editor_markers(false)
	staged.set_surface_textures(images)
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
	# Sample geometry must not become part of an authored world.
	for name in ["Terrain", "CubeA", "CubeB", "Platform", "Ramp"]:
		var fixture := actor.get_node(name)
		actor.remove_child(fixture)
		fixture.free()
	_has_goal = _state.goal != null
	actor.fixture_play = false
	actor.playtest_has_goal = _has_goal
	if _has_goal:
		var xyz: Array = _state.goal
		actor.get_node("Portal").position = Vector3(xyz[0], xyz[1] + 0.94, xyz[2])
	if _prepared_models == null:
		renderer.rebuild(self, _state.objects)
	_bind_authored_character()
	var fixture_commands: Array[Dictionary] = []
	if _has_goal:
		fixture_commands.append({"event":"portal","op":"finish","value":0})
	actor.blocks = fixture_commands
	add_child(actor)
	var button_name := "Ação"
	var joystick_layout := {}
	for record: Dictionary in _state.objects:
		if record.shape == "hud_joystick":
			if record.active and record.visible:
				_joystick_id = record.id
				joystick_layout = record.get("hud_joystick", {})
		elif record.shape == "hud_button":
			if record.active and record.visible:
				_button_id = record.id
				button_name = record.name
		elif record.shape in ["hud_text", "hud_bar"]:
			_hud_targets[record.id] = record.shape
		elif record.shape == "trigger_box":
			if record.active and record.visible:
				_create_authored_trigger(record)
		elif record.shape == "physics_box":
			if record.active and record.visible:
				_create_dynamic_box(record)
		elif record.shape != "camera":
			_create_solid(record)
	_index_cameras()
	actor.configure_authored_hud(_joystick_id > 0, _button_id > 0, button_name)
	actor.configure_authored_joystick_layout(joystick_layout)
	if _state.objects.any(func(record: Dictionary) -> bool: return record.shape in ["hud_text", "hud_bar", "hud_image"] and record.active and record.visible):
		_hud_overlay = HudOverlay.new()
		add_child(_hud_overlay)
		_hud_overlay.populate(_state.objects, _hud_images)
	actor.restarted.connect(_on_restart.bind(true))
	actor.completed.connect(_on_goal)
	loaded = true
	_on_restart()

func _bind_authored_character() -> void:
	# The standalone demo keeps its own player; authored scenes have none unless
	# the user actually adds a controllable Personagem to the scene.
	var body := actor.get_node("Player") as CharacterBody3D
	for record: Dictionary in _state.objects:
		if record.shape != "character":
			continue
		_character_id = record.id
		if not record.active or not record.visible:
			break
		var anchor: Node3D = renderer.get_node(record.id)
		var visual := anchor.get_node_or_null("Shape") as MeshInstance3D
		if visual == null:
			break
		var baked: Transform3D = Transform3D(anchor.basis, Vector3.ZERO) * visual.transform
		var hull := visual.mesh.create_convex_shape()
		if hull == null:
			break
		var points: PackedVector3Array = hull.points
		for i in range(points.size()):
			points[i] = baked * points[i]
		var actual_shape := ConvexPolygonShape3D.new()
		actual_shape.points = points
		(body.get_node("Mesh") as MeshInstance3D).mesh = visual.mesh
		(body.get_node("Mesh") as Node3D).transform = baked
		(body.get_node("Collision") as CollisionShape3D).shape = actual_shape
		body.position = _authored_spawn_position(record, anchor.position)
		if is_instance_valid(_character_visual):
			# Source GLB transforms are local to a cosmetic anchor with the
			# authored scale/orientation. The original hull stays unchanged.
			var carrier := Node3D.new()
			carrier.name = "CharacterVisual"
			carrier.transform = Transform3D(anchor.basis, Vector3.ZERO)
			(body.get_node("Mesh") as MeshInstance3D).hide()
			remove_child(_character_visual)
			carrier.add_child(_character_visual)
			body.add_child(carrier)
		anchor.hide()
		return
	if is_instance_valid(_character_visual):
		_character_visual.free()
	actor.remove_child(body)
	body.free()

func _authored_spawn_position(character: Dictionary, fallback: Vector3) -> Vector3:
	var spawn_id: int = character.get("spawn_point_id", 0)
	if spawn_id <= 0:
		return fallback
	for record: Dictionary in _state.objects:
		if record.id != spawn_id or record.shape != "spawn_point":
			continue
		if not record.active or not record.visible:
			return fallback
		var marker: Node3D = renderer.get_node(spawn_id)
		if marker == null:
			return fallback
		var demo_world := global_transform * actor.transform
		var start: Vector3 = demo_world.affine_inverse() * marker.global_position
		return start if start.is_finite() else fallback
	return fallback

func _runtime_object(id: int) -> Node3D:
	if id == _character_id and is_instance_valid(actor.player):
		return actor.player
	var body: RigidBody3D = _dynamic_boxes.get(id, {}).get("body")
	if is_instance_valid(body):
		return body
	return renderer.get_node(id)

func _create_dynamic_box(record: Dictionary) -> void:
	var anchor: Node3D = renderer.get_node(record.id)
	if anchor == null:
		return
	var dimensions := Vector3(record.scale[0], record.scale[1], record.scale[2])
	var pose := global_transform.affine_inverse() * anchor.global_transform
	if not dimensions.is_finite() or minf(dimensions.x, minf(dimensions.y, dimensions.z)) <= 0.0 or not pose.is_finite():
		return
	pose.basis = pose.basis.orthonormalized()
	var body := RigidBody3D.new()
	body.name = "PhysicsBox_%d" % record.id
	body.transform = pose
	body.mass = float(record.rigid_body.mass)
	body.gravity_scale = 1.0 if record.rigid_body.gravity else 0.0
	var shape := BoxShape3D.new()
	shape.size = dimensions
	var collider := CollisionShape3D.new()
	collider.shape = shape
	body.add_child(collider)
	var mesh := BoxMesh.new()
	mesh.size = dimensions
	var paint := StandardMaterial3D.new()
	paint.albedo_color = Color("#626cdb")
	mesh.material = paint
	var visual := MeshInstance3D.new()
	visual.mesh = mesh
	body.add_child(visual)
	add_child(body)
	_dynamic_boxes[record.id] = {"body": body, "home": pose}

func _physics_process(_delta: float) -> void:
	_joystick_frame = actor.authored_joystick()
	_button_frame = actor.consume_authored_button()
	var transitions := _trigger_events
	_trigger_events = []
	if _program_active and not actor.finished:
		if not _run_frame_events(transitions):
			_program_active = false
			actor.show_program_message("Blocos pausados: " + _program.last_error)
		else:
			_sync_solid_positions()
	_sync_authored_trigger()
	_sync_runtime_camera()

func _run_frame_events(transitions: Array[String]) -> bool:
	for event: String in transitions:
		if not _run_scene_event(event):
			return false
	return _run_scene_event("update") and (not _button_frame or _run_scene_event("button_press"))

func _run_scene_event(event: String) -> bool:
	if not _program.run_event(event):
		return false
	_apply_camera_actions(_program.camera_actions())
	var action := _program.animation_action()
	if not action.is_empty() and is_instance_valid(_character_visual):
		if action[0] == "play":
			_character_loader.select_clip(_character_visual, action[1])
		else:
			_character_loader.reset_visual(_character_visual)
	if is_instance_valid(_hud_overlay):
		_hud_overlay.apply_texts(_program.hud_text_updates())
		_hud_overlay.apply_bars(_program.hud_bar_updates())
	var destination := _program.scene_destination()
	if destination != 0:
		scene_switch_requested.emit(destination, event)
	return true

func _index_cameras() -> void:
	var records := {}
	var legacy_camera := 0
	_camera_start_id = 0
	for record: Dictionary in _state.objects:
		records[record.id] = record
		if record.shape != "camera":
			continue
		_camera_records[record.id] = record
		if record.active and record.visible:
			if record.get("camera_preview", false):
				_camera_start_id = record.id
			elif not record.has("camera_preview") and legacy_camera == 0:
				legacy_camera = record.id
	if _camera_start_id == 0:
		_camera_start_id = legacy_camera
	for record: Dictionary in _state.objects:
		if record.shape == "camera" or record.shape in Graph.HUD_SHAPES:
			continue
		var ancestor: Dictionary = record
		while ancestor.active and ancestor.visible and ancestor.parent_id != 0:
			ancestor = records[ancestor.parent_id]
		if ancestor.active and ancestor.visible:
			_camera_target_shapes[record.id] = record.shape

func _available_camera(id: int) -> Node3D:
	var record: Dictionary = _camera_records.get(id, {})
	# Legacy active represented "use in preview", not a generic enable flag.
	if record.is_empty() or not record.visible or (record.has("camera_preview") and not record.active):
		return null
	var anchor: Node3D = renderer.get_node(id)
	return anchor if is_instance_valid(anchor) and anchor.is_inside_tree() and not anchor.is_queued_for_deletion() else null

func _available_camera_target(id: int) -> Node3D:
	if not _camera_target_shapes.has(id):
		return null
	var target := _runtime_object(id)
	if not is_instance_valid(target) or not target.is_inside_tree() or target.is_queued_for_deletion():
		return null
	# These authored objects can have no rendered marker during play.
	if _camera_target_shapes[id] not in ["collider_box", "trigger_box", "spawn_point"] and not target.is_visible_in_tree():
		return null
	return target

func _apply_camera_actions(actions: Array) -> void:
	for action: Dictionary in actions:
		var id: int = action.args[0]
		var anchor := _available_camera(id)
		match action.op:
			"set_active_camera":
				# An unavailable selection must not leave a broken viewport.
				_active_camera_id = id if anchor != null else _camera_start_id
			"clear_camera_target":
				_camera_targets.erase(id)
			"set_camera_target":
				var target_id: int = action.args[1]
				var target := _available_camera_target(target_id)
				var origin: Variant = action.get("origin")
				if anchor == null or target == null or not origin is Vector3 or not origin.is_finite():
					_camera_targets.erase(id)
				elif _camera_targets.get(id, {}).get("target") != target_id:
					# Capture a reference position once. Repeating the same
					# block in Update must not reset the tracking offset.
					_camera_targets[id] = {"target": target_id, "origin": origin}

func _sync_runtime_camera() -> void:
	var anchor := _available_camera(_active_camera_id)
	if anchor == null and _active_camera_id != 0:
		_camera_targets.erase(_active_camera_id)
		_active_camera_id = _camera_start_id
		anchor = _available_camera(_active_camera_id)
		if anchor == null:
			_active_camera_id = 0
	var offset := Vector3.ZERO
	if anchor != null and _camera_targets.has(_active_camera_id):
		var follow: Dictionary = _camera_targets[_active_camera_id]
		var target := _available_camera_target(follow.target)
		if target == null:
			_camera_targets.erase(_active_camera_id)
		else:
			offset = target.global_position - follow.origin
	# Clearing returns to the authored/base pose. No runtime camera state is
	# ever saved in the document or copied across scene instances.
	actor.configure_authored_camera(anchor, offset)

func _create_authored_trigger(record: Dictionary) -> void:
	var anchor: Node3D = renderer.get_node(record.id)
	if anchor == null:
		return
	var dimensions := Vector3(record.scale[0], record.scale[1], record.scale[2])
	var pose := global_transform.affine_inverse() * anchor.global_transform
	if not dimensions.is_finite() or dimensions.x <= 0.0 or dimensions.y <= 0.0 or dimensions.z <= 0.0 or not pose.is_finite():
		return
	pose.basis = pose.basis.orthonormalized()
	var area := Area3D.new()
	area.collision_layer = 0
	area.monitorable = false
	area.monitoring = is_instance_valid(actor.player)
	area.collision_mask = actor.player.collision_layer if area.monitoring else 0
	area.transform = pose
	var box := BoxShape3D.new()
	box.size = dimensions
	var shape := CollisionShape3D.new()
	shape.shape = box
	area.add_child(shape)
	_trigger_anchor = anchor
	_trigger_area = area
	area.body_entered.connect(_queue_trigger.bind("trigger_enter"))
	area.body_exited.connect(_queue_trigger.bind("trigger_exit"))
	add_child(area)

func _queue_trigger(body: Node3D, event: String) -> void:
	if is_instance_valid(actor.player) and body == actor.player and _trigger_events.size() < MAX_TRIGGER_TRANSITIONS:
		_trigger_events.append(event)

func _sync_authored_trigger() -> void:
	if not is_instance_valid(_trigger_area) or not is_instance_valid(_trigger_anchor):
		return
	var pose := global_transform.affine_inverse() * _trigger_anchor.global_transform
	if pose.is_finite():
		pose.basis = pose.basis.orthonormalized()
		if not _trigger_area.transform.is_equal_approx(pose):
			_trigger_area.transform = pose

func _read_authored_input(op: String, id: int) -> Variant:
	match op:
		"joystick_x": return _joystick_frame.x if id == _joystick_id else 0.0
		"joystick_y": return _joystick_frame.y if id == _joystick_id else 0.0
		"button_pressed": return id == _button_id and _button_frame
	return null

func _create_solid(record: Dictionary) -> void:
	var obj: Node3D = renderer.get_node(record.id)
	if record.shape == "collider_box":
		if obj != null and record.active and record.visible:
			_create_authored_box(record, obj)
		return
	if obj == null or not obj.is_visible_in_tree() or record.shape in ["group", "character", "camera", "point_light", "spawn_point", "world_text", "particles_3d"]:
		return
	if record.shape == "terrain":
		_create_terrain_solid(record.id, obj)
		return
	var points: PackedVector3Array
	var relative: Transform3D
	if record.shape == "model":
		# Legacy GLBs remain decorative; only the author can enable a static box.
		if not record.has("box_collider") or obj.get_node_or_null("ImportedModel") == null:
			return
		var center: Array = record.box_collider.center
		var size: Array = record.box_collider.size
		var midpoint := Vector3(center[0], center[1], center[2])
		var half := 0.5 * Vector3(size[0], size[1], size[2])
		points = PackedVector3Array()
		for x: float in [-1.0, 1.0]:
			for y: float in [-1.0, 1.0]:
				for z: float in [-1.0, 1.0]:
					points.append(midpoint + half * Vector3(x, y, z))
		relative = global_transform.affine_inverse() * obj.global_transform
	else:
		var visual := obj.get_node_or_null("Shape") as MeshInstance3D
		if visual == null:
			return
		var hull := visual.mesh.create_convex_shape()
		if hull == null:
			return
		points = hull.points
		relative = global_transform.affine_inverse() * visual.global_transform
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

func _create_terrain_solid(id: int, anchor: Node3D) -> void:
	var visual := anchor.get_node_or_null("Shape") as MeshInstance3D
	if visual == null or visual.mesh == null:
		return
	var relative := global_transform.affine_inverse() * visual.global_transform
	var faces := visual.mesh.get_faces()
	if not relative.is_finite() or faces.is_empty():
		return
	# Bake orientation and nonuniform scale into the face vertices instead of
	# scaling the collision node. A convex hull would close authored valleys.
	for index in range(faces.size()):
		var point := relative * faces[index]
		if not point.is_finite():
			return
		faces[index] = point
	var shape := ConcavePolygonShape3D.new()
	shape.set_faces(faces)
	var body := StaticBody3D.new()
	body.name = "Terrain_%d" % id
	var collider := CollisionShape3D.new()
	collider.shape = shape
	body.add_child(collider)
	add_child(body)
	_solid_states[id] = {"body": body, "original": anchor.global_position}
	solid_count += 1

func _create_authored_box(record: Dictionary, anchor: Node3D) -> void:
	var dimensions := Vector3(record.scale[0], record.scale[1], record.scale[2])
	var pose := global_transform.affine_inverse() * anchor.global_transform
	if not dimensions.is_finite() or dimensions.x <= 0.0 or dimensions.y <= 0.0 or dimensions.z <= 0.0 or not pose.is_finite():
		return
	pose.basis = pose.basis.orthonormalized()
	var box := BoxShape3D.new()
	box.size = dimensions
	var body := StaticBody3D.new()
	body.transform = pose
	var collider := CollisionShape3D.new()
	collider.shape = box
	body.add_child(collider)
	add_child(body)
	_solid_states[record.id] = {"body": body, "original": anchor.global_position, "offset": pose.origin}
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
		var moved: Vector3 = entry.get("offset", Vector3.ZERO) + global_basis.inverse() * delta
		var body: StaticBody3D = entry.body
		if not body.position.is_equal_approx(moved):
			body.position = moved

func _on_restart(requested := false) -> void:
	_active_camera_id = _camera_start_id
	_camera_targets.clear()
	if is_instance_valid(_character_visual):
		_character_loader.reset_visual(_character_visual)
	if is_instance_valid(_hud_overlay):
		_hud_overlay.reset_widgets()
	_joystick_frame = Vector2.ZERO
	_button_frame = false
	_trigger_events.clear()
	for record: Dictionary in _state.objects:
		var obj: Node3D = renderer.get_node(record.id)
		if obj != null:
			obj.position = Vector3(record.position[0], record.position[1], record.position[2])
			if record.shape == "particles_3d":
				var emitter := obj.get_node_or_null("Particles") as CPUParticles3D
				if emitter != null:
					emitter.restart()
	for entry: Dictionary in _dynamic_boxes.values():
		var body: RigidBody3D = entry.body
		body.transform = entry.home
		body.linear_velocity = Vector3.ZERO
		body.angular_velocity = Vector3.ZERO
		body.sleeping = false
		body.reset_physics_interpolation()
	_program_active = not _defined_program.is_empty() and _program.configure(_defined_program, _runtime_object, _character_id, _read_authored_input, _hud_targets, _character_loader.clip_names(_character_visual))
	_execute("start")
	if _program_active and not _run_scene_event("start"):
		_program_active = false
	if not _defined_program.is_empty() and not _program_active:
		actor.show_program_message("Blocos pausados: " + _program.last_error)
	_sync_solid_positions()
	_sync_authored_trigger()
	_sync_runtime_camera()
	if requested:
		scene_restarted.emit()

func _on_goal() -> void:
	_execute("goal")

func _execute(key: String) -> void:
	for block: Dictionary in _state.scripts.get(key, []):
		match block.op:
			"move":
				if not is_instance_valid(actor.player):
					continue
				var motion: Vector3 = DIRECTIONS[block.arg]
				if not actor.player.test_move(actor.player.global_transform, motion):
					actor.player.global_position += motion
			"message":
				actor.show_program_message(block.arg)
			"win":
				actor.finish_from_block()
				break
