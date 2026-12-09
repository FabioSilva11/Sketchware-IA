extends RefCounted
## v4 is independent from the legacy SceneModel. Transforms are local; rotations are degrees.
## IDs are positive integers, and parent_id == 0 denotes the scene root.
const Legacy = preload("res://game3d/scene_model.gd")
const BlockProgram = preload("res://game3d/scene_block_program.gd")
const VERSION := 4
const MAX_OBJECTS := 256
const MAX_ID := 2147483647
const HISTORY_LIMIT := 32
const SHAPES := ["cube", "sphere", "cylinder", "capsule", "plane", "cone", "pyramid", "torus", "platform", "group", "model", "ramp", "triangular_prism", "hemisphere", "character", "hud_button", "hud_joystick", "camera", "point_light", "collider_box", "trigger_box", "spawn_point", "physics_box", "world_text", "particles_3d", "hud_text", "hud_bar", "hud_image", "terrain"]
const LABELS := {"cube": "Cubo", "sphere": "Esfera", "cylinder": "Cilindro", "capsule": "Cápsula", "plane": "Plano", "cone": "Cone", "pyramid": "Pirâmide", "torus": "Toro", "platform": "Plataforma", "group": "Objeto vazio", "model": "Modelo GLB", "ramp": "Rampa", "triangular_prism": "Prisma triangular", "hemisphere": "Hemisfério", "character": "Personagem", "hud_button": "Botão HUD", "hud_joystick": "Joystick HUD", "camera": "Câmera", "point_light": "Luz pontual", "collider_box": "Colisor de caixa", "trigger_box": "Gatilho", "spawn_point": "Ponto de início", "physics_box": "Corpo físico (caixa)", "world_text": "Texto 3D", "particles_3d": "Partículas 3D", "hud_text": "Texto HUD", "hud_bar": "Barra HUD", "hud_image": "Imagem HUD", "terrain": "Terreno"}
const SURFACE_TEXTURE_SHAPES := ["terrain", "cube", "plane", "platform", "ramp"]
const HUD_SHAPES := ["hud_button", "hud_joystick", "hud_text", "hud_bar", "hud_image"]
const SINGLETON_SHAPES := ["character", "hud_button", "hud_joystick", "trigger_box", "spawn_point"]
const TERRAIN_SURFACES := ["grass", "earth", "stone"]
const MAX_POINT_LIGHTS := 4
const MAX_BOX_COLLIDERS := 24
const MAX_PHYSICS_BOXES := 8
const MAX_EMITTERS := 8
const MAX_HUD_TEXTS := 16
const MAX_HUD_BARS := 16
const FIELDS := ["id", "parent_id", "shape", "name", "tags", "active", "visible", "locked", "position", "rotation", "scale"]
const MAX_POSITION := 1000.0
const MAX_ROTATION := 360000.0
const MIN_SCALE := 0.01
const MAX_SCALE := 100.0
const MAX_JSON_BYTES := 1024 * 1024

var _state := {"version": VERSION, "next_id": 1, "objects": [], "goal": null, "scripts": {}}
var _past: Array[Dictionary] = []
var _future: Array[Dictionary] = []

func snapshot() -> Dictionary:
	return _state.duplicate(true)

func objects() -> Array:
	return _state.objects.duplicate(true)

func get_object(id: int) -> Dictionary:
	for record: Dictionary in _state.objects:
		if record.id == id:
			return record.duplicate(true)
	return {}

func children_of(parent_id: int = 0) -> Array[int]:
	var result: Array[int] = []
	for record: Dictionary in _state.objects:
		if record.parent_id == parent_id:
			result.append(record.id)
	return result

func load_snapshot(value: Variant) -> bool:
	var validated := _validate(value)
	if validated.is_empty():
		return false
	_state = validated
	_past.clear()
	_future.clear()
	return true

func from_json(source: String) -> bool:
	if source.length() > MAX_JSON_BYTES or source.to_utf8_buffer().size() > MAX_JSON_BYTES:
		return false
	var parser := JSON.new()
	return parser.parse(source) == OK and load_snapshot(parser.data)

func to_json() -> String:
	return JSON.stringify(_state, "", true, true)

func from_legacy(model: RefCounted) -> bool:
	if not model is Legacy or model.cubes.size() > Legacy.MAX_OBJECTS:
		return false
	var next := {"version": VERSION, "next_id": 1, "objects": [], "goal": null, "scripts": model.scripts}
	var validator := Legacy.new()
	for cell: Vector3i in model.cubes:
		var shape: String = model.shape_at(cell)
		if not validator.add_cube(cell, shape):
			return false
		var record := _record(next.next_id, shape, "", 0)
		record.position = [cell.x, cell.y, cell.z]
		next.objects.append(record)
		next.next_id += 1
	if model.goal != null:
		if not model.goal is Vector3i or not validator.set_goal(model.goal):
			return false
		next.goal = [model.goal.x, model.goal.y, model.goal.z]
	return load_snapshot(next)

## Return null rather than losing 3D-only transforms, hierarchy or metadata.
func to_legacy() -> RefCounted:
	if _state.has("program"):
		return null
	var model := Legacy.new()
	for record: Dictionary in _state.objects:
		if record.shape in ["model", "camera", "terrain", "collider_box", "physics_box", "world_text", "particles_3d", "hud_text", "hud_bar", "hud_image"] or record.shape in SINGLETON_SHAPES or record.has("surface_texture"):
			return null
		if record.parent_id != 0 or record.name != LABELS[record.shape] or not record.tags.is_empty() or not record.active or not record.visible or record.locked:
			return null
		if record.rotation != [0.0, 0.0, 0.0] or record.scale != [1.0, 1.0, 1.0]:
			return null
		var cell: Variant = _legacy_cell(record.position, Legacy.GRID_LIMIT)
		if cell == null or not model.add_cube(cell, record.shape):
			return null
	if _state.goal != null:
		if not model.set_goal(_legacy_cell(_state.goal, Legacy.GOAL_LIMIT)):
			return null
	if not model.set_scripts(_state.scripts):
		return null
	return model

func add_object(shape: String, name: String = "", parent_id: int = 0) -> int:
	return add_object_at(shape, Vector3.ZERO, name, parent_id)

func add_object_at(shape: String, position: Vector3, name: String = "", parent_id: int = 0) -> int:
	if shape == "model":
		return 0
	return _add_record(shape, position, name, parent_id, "")

## A model is content-addressed, not an absolute/relative file path.
## The project storage owner supplies the bytes; the document keeps only the ID.
func add_model(asset_id: String, position := Vector3.ZERO, name := "", parent_id := 0) -> int:
	if not is_model_asset_id(asset_id):
		return 0
	return _add_record("model", position, name, parent_id, asset_id)

static func is_model_asset_id(value: Variant) -> bool:
	if not value is String or value.length() != 64:
		return false
	for index in range(64):
		var code: int = value.unicode_at(index)
		if not ((code >= 48 and code <= 57) or (code >= 97 and code <= 102)):
			return false
	return true

func _add_record(shape: String, position: Vector3, name: String, parent_id: int, asset_id: String) -> int:
	var id: int = _state.next_id
	if id > MAX_ID or _state.objects.size() >= MAX_OBJECTS or shape not in SHAPES:
		return 0
	if parent_id != 0:
		var parent := get_object(parent_id)
		if parent.is_empty() or parent.locked:
			return 0
	var next := snapshot()
	var item := _record(id, shape, name, parent_id)
	item.position = _axes(position)
	if shape == "camera":
		item.position[1] += 3.0
		item.rotation[0] = -18.0
		item.camera_preview = false
	elif shape == "point_light":
		item.position[1] += 1.8
		item.point_light = {"color": "#FFFFFF", "energy": 1.4, "range": 6.0}
	elif shape == "physics_box":
		item.position[1] += 3.0
		item.rigid_body = {"mass": 1.0, "gravity": true}
	if shape == "terrain":
		item.scale = [16.0, 1.0, 16.0]
		item.terrain = {"surface": "grass", "heights": [0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0]}
	if shape == "particles_3d":
		item.emitter = {"amount": 24, "lifetime": 1.5, "speed": 3.0, "size": 0.16,
			"color": "#FFAA40", "gravity_y": -2.0, "spread": 35.0, "loop": true}
	if shape == "world_text":
		item.world_text = "Texto"
	if shape == "hud_text":
		item.hud_text = {"text": "Texto", "color": "#FFFFFF", "x": 80, "y": 80, "width": 340, "height": 100}
	if shape == "hud_joystick":
		item.hud_joystick = {"x": 40, "y": 720, "width": 260, "height": 240}
	if shape == "hud_bar":
		item.hud_bar = {"value": 100, "color": "#22C55E", "x": 80, "y": 80, "width": 360, "height": 80}
	if shape == "model":
		item.asset_id = asset_id
	next.objects.append(item)
	next.next_id += 1
	return id if _commit(next) else 0

func update_object(id: int, changes: Dictionary) -> bool:
	var record := get_object(id)
	if record.is_empty():
		return false
	if record.locked and (changes.size() != 1 or not changes.has("locked")):
		return false
	if changes.has("shape") and (changes.shape == "model") != (record.shape == "model"):
		return false
	if changes.has("parent_id") and changes.parent_id != record.parent_id and changes.parent_id != 0:
		if not _integer(changes.parent_id, 1, MAX_ID):
			return false
		var parent := get_object(int(changes.parent_id))
		if parent.is_empty() or parent.locked:
			return false
	for key: Variant in changes:
		if key == "surface_texture":
			if record.shape not in SURFACE_TEXTURE_SHAPES:
				return false
			if changes[key] == null:
				record.erase(key)
			else:
				record[key] = changes[key]
			continue
		if key in ["spawn_point_id", "character_visual"]:
			if record.shape != "character":
				return false
			if changes[key] == null:
				record.erase(key)
			else:
				record[key] = changes[key]
			continue
		var shape_setting: bool = ((key == "point_light" and record.shape == "point_light")
			or (key == "rigid_body" and record.shape == "physics_box")
			or (key == "world_text" and record.shape == "world_text")
			or (key == "emitter" and record.shape == "particles_3d")
			or (key == "hud_text" and record.shape == "hud_text")
			or (key == "hud_bar" and record.shape == "hud_bar")
			or (key == "hud_joystick" and record.shape == "hud_joystick")
			or (key == "hud_image" and record.shape == "hud_image")
			or (key == "camera_preview" and record.shape == "camera")
			or (key == "terrain" and record.shape == "terrain"))
		if key == "id" or (key not in FIELDS and not shape_setting):
			return false
		record[key] = changes[key]
	var next := snapshot()
	for i: int in range(next.objects.size()):
		if next.objects[i].id == id:
			next.objects[i] = record
			return _commit(next)
	return false

func set_transform(id: int, position: Vector3, rotation_degrees: Vector3, scale: Vector3) -> bool:
	var scale_axes := _axes(scale)
	# A Vector3 stores float32 components on standard Godot builds; keep the 0.01 boundary usable.
	var rounded_minimum := Vector3(MIN_SCALE, 0.0, 0.0).x
	for i: int in range(3):
		if scale_axes[i] == rounded_minimum:
			scale_axes[i] = MIN_SCALE
	return update_object(id, {"position": _axes(position), "rotation": _axes(rotation_degrees), "scale": scale_axes})

## Reparenting keeps the existing local transform, not its world pose.
func reparent(id: int, parent_id: int) -> bool:
	return update_object(id, {"parent_id": parent_id})

func remove_object(id: int) -> bool:
	var branch := _subtree(id)
	if branch.is_empty():
		return false
	var next := snapshot()
	var remaining := []
	for record: Dictionary in next.objects:
		if not branch.has(record.id):
			remaining.append(record)
		elif record.locked:
			return false
	next.objects = remaining
	return _commit(next)

func duplicate_object(id: int) -> int:
	var branch := _subtree(id)
	var first: int = _state.next_id
	if branch.is_empty() or first + branch.size() - 1 > MAX_ID or _state.objects.size() + branch.size() > MAX_OBJECTS:
		return 0
	var source := get_object(id)
	if source.shape == "camera":
		return 0
	var parent_id: int = source.parent_id
	if parent_id != 0 and get_object(parent_id).locked:
		return 0
	var next := snapshot()
	var remap := {}
	for old: int in branch:
		remap[old] = next.next_id
		next.next_id += 1
	for old: int in branch:
		var copy := get_object(old)
		copy.id = remap[old]
		copy.parent_id = remap.get(copy.parent_id, copy.parent_id)
		next.objects.append(copy)
	return first if _commit(next) else 0

func set_goal(value: Variant) -> bool:
	var next := snapshot()
	next.goal = [value.x, value.y, value.z] if value is Vector3i else value
	return _commit(next)

func set_scripts(value: Dictionary) -> bool:
	var next := snapshot()
	next.scripts = value
	return _commit(next)

## Adds/replaces the optional typed block program. Null clears the field.
## The legacy scripts dictionary is independent and remains untouched.
func set_program(value: Variant) -> bool:
	var next := snapshot()
	if value == null:
		next.erase("program")
	else:
		next.program = value
	return _commit(next)

func can_undo() -> bool:
	return not _past.is_empty()

func can_redo() -> bool:
	return not _future.is_empty()

func undo() -> bool:
	return _restore(_past, _future)

func redo() -> bool:
	return _restore(_future, _past)

func _restore(from: Array[Dictionary], into: Array[Dictionary]) -> bool:
	if from.is_empty():
		return false
	_push(into, _state)
	var high_water: int = _state.next_id
	_state = from.pop_back()
	_state.next_id = maxi(high_water, _state.next_id)
	return true

func _push(history: Array[Dictionary], value: Dictionary) -> void:
	history.append(value)
	if history.size() > HISTORY_LIMIT:
		history.pop_front()

func _commit(value: Dictionary) -> bool:
	var validated := _validate(value)
	if validated.is_empty():
		return false
	if validated == _state:
		return true
	_push(_past, _state)
	_state = validated
	_future.clear()
	return true

func _subtree(id: int) -> Array[int]:
	var branch: Array[int] = []
	if get_object(id).is_empty():
		return branch
	branch.append(id)
	var index := 0
	while index < branch.size():
		branch.append_array(children_of(branch[index]))
		index += 1
	return branch

func _record(id: int, shape: String, name: String, parent_id: int) -> Dictionary:
	return {"id": id, "parent_id": parent_id, "shape": shape,
		"name": LABELS[shape] if name.is_empty() else name, "tags": [], "active": true, "visible": true,
		"locked": false, "position": [0.0, 0.0, 0.0], "rotation": [0.0, 0.0, 0.0], "scale": [1.0, 1.0, 1.0]}

func _validate(value: Variant) -> Dictionary:
	if not value is Dictionary or not value.has("goal"):
		return {}
	if value.size() != (6 if value.has("program") else 5):
		return {}
	var entries: Variant = value.get("objects")
	var next_id: Variant = value.get("next_id")
	if value.get("version") != VERSION or not _integer(next_id, 1, MAX_ID + 1) or not entries is Array or entries.size() > MAX_OBJECTS:
		return {}
	var validated: Array[Dictionary] = []
	var parents := {}
	var shapes := {}
	var singleton_shapes := {}
	var preview_camera := false
	var point_lights := 0
	var box_colliders := 0
	var physics_boxes := 0
	var emitters := 0
	var hud_texts := 0
	var hud_bars := 0
	var hud_images := 0
	for entry: Variant in entries:
		var record := _validate_record(entry)
		if record.is_empty() or parents.has(record.id) or record.id >= next_id:
			return {}
		if record.shape in SINGLETON_SHAPES:
			if singleton_shapes.has(record.shape) or record.parent_id != 0:
				return {}
			singleton_shapes[record.shape] = true
		if record.shape == "camera":
			if record.parent_id != 0 or (record.get("camera_preview", false) and preview_camera):
				return {}
			preview_camera = preview_camera or record.get("camera_preview", false)
		if record.shape == "hud_text":
			hud_texts += 1
			if hud_texts > MAX_HUD_TEXTS or record.parent_id != 0:
				return {}
		if record.shape == "hud_bar":
			hud_bars += 1
			if hud_bars > MAX_HUD_BARS or record.parent_id != 0:
				return {}
		if record.shape == "hud_image":
			hud_images += 1
			if hud_images > 16 or record.parent_id != 0:
				return {}
		if record.shape == "particles_3d":
			emitters += 1
			if emitters > MAX_EMITTERS:
				return {}
		if record.shape == "point_light":
			point_lights += 1
			if point_lights > MAX_POINT_LIGHTS or record.parent_id != 0:
				return {}
		if record.shape == "collider_box":
			box_colliders += 1
			if box_colliders > MAX_BOX_COLLIDERS or record.parent_id != 0:
				return {}
		if record.shape == "physics_box":
			physics_boxes += 1
			if physics_boxes > MAX_PHYSICS_BOXES or record.parent_id != 0:
				return {}
		shapes[record.id] = record.shape
		parents[record.id] = record.parent_id
		validated.append(record)
	for record: Dictionary in validated:
		if record.has("spawn_point_id") and shapes.get(record.spawn_point_id) != "spawn_point":
			return {}
	for id: int in parents:
		var parent_shape: Variant = shapes.get(parents[id])
		if parent_shape in SINGLETON_SHAPES or parent_shape in ["camera", "point_light", "collider_box", "physics_box", "hud_text", "hud_bar", "hud_image"]:
			return {}
		var path := {}
		var ancestor := id
		while ancestor != 0:
			if not parents.has(ancestor) or path.has(ancestor):
				return {}
			path[ancestor] = true
			ancestor = parents[ancestor]
	var goal_cell: Variant = null
	if value.goal != null:
		var cell: Variant = _legacy_cell(value.goal, Legacy.GOAL_LIMIT)
		if cell == null:
			return {}
		goal_cell = [cell.x, cell.y, cell.z]
	var legacy := Legacy.new()
	if not value.get("scripts") is Dictionary or not legacy.set_scripts(value.scripts):
		return {}
	var result := {"version": VERSION, "next_id": int(next_id), "objects": validated, "goal": goal_cell, "scripts": legacy.scripts}
	if value.has("program"):
		var program: Variant = BlockProgram.new().canonical_schema(value.program, func(id: int) -> bool: return parents.has(id))
		if program == null:
			return {}
		for commands: Array in program.values():
			for command: Dictionary in commands:
				if not _valid_typed_targets(command, shapes):
					return {}
		result.program = program
	return result

## The canonical schema checked operand types, object existence, and bounded nesting.
## Object-targeted operations all store the literal ID as their first operand.
func _valid_typed_targets(block: Dictionary, shapes: Dictionary) -> bool:
	match block.op:
		"set_active_camera", "set_camera_target", "clear_camera_target":
			if shapes.get(int(block.args[0])) != "camera":
				return false
			if block.op == "set_camera_target":
				var target_shape: Variant = shapes.get(int(block.args[1]))
				if target_shape == "camera" or target_shape in HUD_SHAPES:
					return false
		"joystick_x", "joystick_y":
			if shapes.get(int(block.args[0])) != "hud_joystick":
				return false
		"button_pressed":
			if shapes.get(int(block.args[0])) != "hud_button":
				return false
		"set_hud_text", "set_hud_bar":
			var expected := "hud_text" if block.op == "set_hud_text" else "hud_bar"
			if shapes.get(int(block.args[0])) != expected:
				return false
		"bind_joystick", "bind_jump", "set_velocity", "get_velocity_x", "get_velocity_y", "get_velocity_z", "is_grounded", "play_character_animation", "stop_character_animation":
			if shapes.get(int(block.args[0])) != "character":
				return false
		"set_xyz", "move_xyz":
			var target_shape: Variant = shapes.get(int(block.args[0]))
			if target_shape == "physics_box" or target_shape in HUD_SHAPES:
				return false
		"get_x", "get_y", "get_z":
			if shapes.get(int(block.args[0])) in HUD_SHAPES:
				return false
	for argument: Variant in block.args:
		if argument is Dictionary and not _valid_typed_targets(argument, shapes):
			return false
	for branch: String in ["body", "else"]:
		if block.has(branch):
			for command: Dictionary in block[branch]:
				if not _valid_typed_targets(command, shapes):
					return false
	return true

static func _clip_name(value: Variant) -> bool:
	if not value is String or value.is_empty() or value.length() > 32:
		return false
	for index in range(value.length()):
		var code: int = value.unicode_at(index)
		if not ((code >= 65 and code <= 90) or (code >= 97 and code <= 122)
			or (index > 0 and ((code >= 48 and code <= 57) or code == 95))):
			return false
	return true

func _validate_record(value: Variant) -> Dictionary:
	if not value is Dictionary:
		return {}
	var is_model: bool = value.get("shape") == "model"
	var has_box: bool = is_model and value.has("box_collider")
	var is_character: bool = value.get("shape") == "character"
	var has_controls: bool = is_character and value.has("character_controls")
	var has_spawn: bool = is_character and value.has("spawn_point_id")
	var has_visual: bool = is_character and value.has("character_visual")
	var is_point_light: bool = value.get("shape") == "point_light"
	var is_physics_box: bool = value.get("shape") == "physics_box"
	var is_world_text: bool = value.get("shape") == "world_text"
	var is_emitter: bool = value.get("shape") == "particles_3d"
	var is_hud_text: bool = value.get("shape") == "hud_text"
	var is_hud_bar: bool = value.get("shape") == "hud_bar"
	var is_hud_image: bool = value.get("shape") == "hud_image"
	var is_terrain: bool = value.get("shape") == "terrain"
	var has_texture: bool = value.has("surface_texture") and value.get("shape") in SURFACE_TEXTURE_SHAPES
	var has_camera_preview: bool = value.get("shape") == "camera" and value.has("camera_preview")
	var joystick_layout: bool = value.get("shape") == "hud_joystick" and value.has("hud_joystick")
	if value.size() != FIELDS.size() + (1 if is_model else 0) + (1 if has_box or has_controls or is_point_light or is_physics_box or is_world_text or is_emitter or is_hud_text or is_hud_bar or is_hud_image or joystick_layout else 0) + (1 if has_spawn else 0) + (1 if has_visual else 0) + (1 if has_camera_preview else 0) + (1 if is_terrain else 0) + (1 if has_texture else 0):
		return {}
	if is_model and not is_model_asset_id(value.get("asset_id")):
		return {}
	for key: String in FIELDS:
		if not value.has(key):
			return {}
	if not _integer(value.id, 1, MAX_ID) or not _integer(value.parent_id, 0, MAX_ID):
		return {}
	if not value.shape is String or value.shape not in SHAPES or not _label(value.name, 80):
		return {}
	if not value.tags is Array or value.tags.size() > 16:
		return {}
	var tags := []
	for tag: Variant in value.tags:
		if not _label(tag, 32) or tag in tags:
			return {}
		tags.append(tag)
	for flag: String in ["active", "visible", "locked"]:
		if not value[flag] is bool:
			return {}
	var pos := _bounded_axes(value.position, -MAX_POSITION, MAX_POSITION)
	var rot := _bounded_axes(value.rotation, -MAX_ROTATION, MAX_ROTATION)
	var size := _bounded_axes(value.scale, MIN_SCALE, MAX_SCALE)
	if pos.is_empty() or rot.is_empty() or size.is_empty():
		return {}
	if value.shape in HUD_SHAPES and (pos != [0.0, 0.0, 0.0] or rot != [0.0, 0.0, 0.0]):
		return {}
	if (value.shape in HUD_SHAPES or value.shape in ["camera", "spawn_point"] or is_point_light) and size != [1.0, 1.0, 1.0]:
		return {}
	var record := {"id": int(value.id), "parent_id": int(value.parent_id), "shape": value.shape, "name": value.name, "tags": tags,
		"active": value.active, "visible": value.visible, "locked": value.locked, "position": pos, "rotation": rot, "scale": size}
	if is_terrain:
		var setting := _validate_terrain(value.get("terrain"))
		if setting.is_empty():
			return {}
		record.terrain = setting
	if has_texture:
		var binding: Variant = value.get("surface_texture")
		if not binding is Dictionary or binding.size() != 2 or not is_model_asset_id(binding.get("asset_id")) \
				or binding.get("format") not in ["png", "jpg"]:
			return {}
		record.surface_texture = {"asset_id": binding.asset_id, "format": binding.format}
	if has_camera_preview:
		if not value.camera_preview is bool:
			return {}
		record.camera_preview = value.camera_preview
	if is_model:
		record.asset_id = value.asset_id
	if has_box:
		var box: Variant = value.box_collider
		if not box is Dictionary or box.size() != 2:
			return {}
		var box_center := _bounded_axes(box.get("center"), -100.0, 100.0)
		var box_size := _bounded_axes(box.get("size"), 0.01, 100.0)
		if box_center.is_empty() or box_size.is_empty():
			return {}
		record.box_collider = {"center": box_center, "size": box_size}
	if has_controls:
		var controls: Variant = value.character_controls
		if not controls is Dictionary or controls.size() != 2:
			return {}
		var speed: Variant = controls.get("speed")
		var jump: Variant = controls.get("jump")
		if not _bounded_axis_value(speed, 0.1, 12.0) or not _bounded_axis_value(jump, 0.1, 12.0):
			return {}
		record.character_controls = {"speed": float(speed), "jump": float(jump)}
	if has_spawn:
		if not _integer(value.spawn_point_id, 1, MAX_ID):
			return {}
		record.spawn_point_id = int(value.spawn_point_id)
	if has_visual:
		var visual: Variant = value.get("character_visual")
		if not visual is Dictionary or not is_model_asset_id(visual.get("asset_id")):
			return {}
		if visual.size() != (2 if visual.has("clip") else 1) or (visual.has("clip") and not _clip_name(visual.clip)):
			return {}
		# Older local authoring may carry a clip. It no longer authorizes playback.
		record.character_visual = {"asset_id": visual.asset_id}
	if is_point_light:
		var light: Variant = value.get("point_light")
		if not light is Dictionary or light.size() != 3:
			return {}
		var color: Variant = light.get("color")
		var energy: Variant = light.get("energy")
		var light_range: Variant = light.get("range")
		if not _valid_light_color(color) or not _bounded_axis_value(energy, 0.0, 4.0) or not _bounded_axis_value(light_range, 0.25, 30.0):
			return {}
		record.point_light = {"color": color, "energy": float(energy), "range": float(light_range)}
	if is_physics_box:
		var body: Variant = value.get("rigid_body")
		if not body is Dictionary or body.size() != 2:
			return {}
		var mass: Variant = body.get("mass")
		var gravity: Variant = body.get("gravity")
		if not _bounded_axis_value(mass, 0.1, 100.0) or not gravity is bool:
			return {}
		record.rigid_body = {"mass": float(mass), "gravity": gravity}
	if is_world_text:
		var caption: Variant = value.get("world_text")
		if not _label(caption, 80):
			return {}
		for i: int in range(caption.length()):
			var code: int = caption.unicode_at(i)
			if (code >= 0xd800 and code <= 0xdfff) or code == 0x2028 or code == 0x2029:
				return {}
		record.world_text = caption
	if is_emitter:
		var emitter := _validate_emitter(value.get("emitter"))
		if emitter.is_empty():
			return {}
		record.emitter = emitter
	if is_hud_text:
		var screen_text := _validate_hud_text(value.get("hud_text"))
		if screen_text.is_empty():
			return {}
		record.hud_text = screen_text
	if is_hud_bar:
		var layout := _validate_hud_layout(value.get("hud_bar"))
		if layout.is_empty() or not _integer(value.hud_bar.get("value"), 0, 100):
			return {}
		layout.value = int(value.hud_bar.value)
		record.hud_bar = layout
	if is_hud_image:
		var config: Variant = value.get("hud_image")
		if not config is Dictionary or config.size() != 6 or not is_model_asset_id(config.get("asset_id")) \
				or config.get("format") not in ["png", "jpg", "webp"]:
			return {}
		var layout := _validate_hud_geometry(config)
		if layout.is_empty():
			return {}
		layout.asset_id = config.asset_id
		layout.format = config.format
		record.hud_image = layout
	if joystick_layout:
		var joystick: Variant = value.hud_joystick
		if not joystick is Dictionary or joystick.size() != 4:
			return {}
		var layout := _validate_hud_geometry(joystick)
		if layout.is_empty():
			return {}
		record.hud_joystick = layout
	return record

func _validate_terrain(config: Variant) -> Dictionary:
	if not config is Dictionary or config.size() != 2 or config.get("surface") not in TERRAIN_SURFACES:
		return {}
	var samples: Variant = config.get("heights")
	if not samples is Array or samples.size() != 9:
		return {}
	var heights: Array[float] = []
	for sample: Variant in samples:
		if not _bounded_axis_value(sample, -4.0, 8.0):
			return {}
		heights.append(float(sample))
	return {"surface": config.surface, "heights": heights}

func _validate_hud_text(config: Variant) -> Dictionary:
	var layout := _validate_hud_layout(config)
	if layout.is_empty():
		return {}
	var caption: Variant = config.get("text")
	if not _label(caption, 80):
		return {}
	for i: int in range(caption.length()):
		var code: int = caption.unicode_at(i)
		if (code >= 0xd800 and code <= 0xdfff) or code == 0x2028 or code == 0x2029:
			return {}
	layout.text = caption
	return layout

func _validate_hud_layout(config: Variant) -> Dictionary:
	if not config is Dictionary or config.size() != 6 or not _valid_light_color(config.get("color")) or config.color != config.color.to_upper():
		return {}
	var layout := _validate_hud_geometry(config)
	if not layout.is_empty():
		layout.color = config.color
	return layout

func _validate_hud_geometry(config: Dictionary) -> Dictionary:
	for coord: String in ["x", "y"]:
		if not _integer(config.get(coord), 0, 950):
			return {}
	for dimension: String in ["width", "height"]:
		if not _integer(config.get(dimension), 50, 1000):
			return {}
	if config.x + config.width > 1000 or config.y + config.height > 1000:
		return {}
	return {"x": int(config.x), "y": int(config.y),
		"width": int(config.width), "height": int(config.height)}

func _validate_emitter(config: Variant) -> Dictionary:
	if not config is Dictionary or config.size() != 8:
		return {}
	if not _integer(config.get("amount"), 1, 96) or not config.get("loop") is bool or not _valid_light_color(config.get("color")):
		return {}
	if not _bounded_axis_value(config.get("lifetime"), 0.1, 6.0) \
		or not _bounded_axis_value(config.get("speed"), 0.0, 20.0) \
		or not _bounded_axis_value(config.get("size"), 0.02, 1.0) \
		or not _bounded_axis_value(config.get("gravity_y"), -30.0, 30.0) \
		or not _bounded_axis_value(config.get("spread"), 0.0, 180.0):
		return {}
	return {"amount": int(config.amount), "lifetime": float(config.lifetime), "speed": float(config.speed),
		"size": float(config.size), "color": config.color, "gravity_y": float(config.gravity_y),
		"spread": float(config.spread), "loop": config.loop}

func _valid_light_color(value: Variant) -> bool:
	if not value is String or value.length() != 7 or not value.begins_with("#"):
		return false
	for i in range(1, 7):
		var code: int = value.unicode_at(i)
		if not ((code >= 48 and code <= 57) or (code >= 65 and code <= 70) or (code >= 97 and code <= 102)):
			return false
	return true

func _bounded_axis_value(value: Variant, minimum: float, maximum: float) -> bool:
	return (value is int or value is float) and is_finite(float(value)) and value >= minimum and value <= maximum

func _label(value: Variant, length_limit: int) -> bool:
	if not value is String or value.strip_edges().is_empty() or value.length() > length_limit:
		return false
	for index: int in range(value.length()):
		if value.unicode_at(index) < 32:
			return false
	return true

func _axes(value: Vector3) -> Array:
	return [value.x, value.y, value.z]

func _number(value: Variant, minimum: float, maximum: float) -> bool:
	return (value is int or value is float) and is_finite(float(value)) and float(value) >= minimum and float(value) <= maximum

func _integer(value: Variant, minimum: int, maximum: int) -> bool:
	return _number(value, minimum, maximum) and float(value) == floorf(float(value))

func _bounded_axes(value: Variant, minimum: float, maximum: float) -> Array:
	if not value is Array or value.size() != 3:
		return []
	var result := []
	for axis: Variant in value:
		if not _number(axis, minimum, maximum):
			return []
		result.append(float(axis))
	return result

func _legacy_cell(value: Variant, limit: int) -> Variant:
	if not value is Array or value.size() != 3 or not _integer(value[0], -limit, limit) or not _integer(value[1], 0, 0) or not _integer(value[2], -limit, limit):
		return null
	return Vector3i(int(value[0]), 0, int(value[2]))
