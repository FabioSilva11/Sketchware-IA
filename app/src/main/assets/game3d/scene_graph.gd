extends RefCounted
## v4 is independent from the legacy SceneModel. Transforms are local; rotations are degrees.
## IDs are positive integers, and parent_id == 0 denotes the scene root.
const Legacy = preload("res://game3d/scene_model.gd")
const BlockProgram = preload("res://game3d/scene_block_program.gd")
const VERSION := 4
const MAX_OBJECTS := 256
const MAX_ID := 2147483647
const HISTORY_LIMIT := 32
const SHAPES := ["cube", "sphere", "cylinder", "capsule", "plane", "cone", "pyramid", "torus", "platform", "group", "model"]
const LABELS := {"cube": "Cubo", "sphere": "Esfera", "cylinder": "Cilindro", "capsule": "Cápsula", "plane": "Plano", "cone": "Cone", "pyramid": "Pirâmide", "torus": "Toro", "platform": "Plataforma", "group": "Grupo", "model": "Modelo GLB"}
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
		if record.shape == "model":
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
		if key == "id" or key not in FIELDS:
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
	var parent_id: int = get_object(id).parent_id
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
	for entry: Variant in entries:
		var record := _validate_record(entry)
		if record.is_empty() or parents.has(record.id) or record.id >= next_id:
			return {}
		parents[record.id] = record.parent_id
		validated.append(record)
	for id: int in parents:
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
		result.program = program
	return result

func _validate_record(value: Variant) -> Dictionary:
	if not value is Dictionary:
		return {}
	var is_model: bool = value.get("shape") == "model"
	if value.size() != FIELDS.size() + (1 if is_model else 0):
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
	var record := {"id": int(value.id), "parent_id": int(value.parent_id), "shape": value.shape, "name": value.name, "tags": tags,
		"active": value.active, "visible": value.visible, "locked": value.locked, "position": pos, "rotation": rot, "scale": size}
	if is_model:
		record.asset_id = value.asset_id
	return record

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
