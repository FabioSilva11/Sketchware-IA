extends RefCounted

const MAX_OBJECTS := 64
const GRID_LIMIT := 8
const GOAL_LIMIT := 5
const MAX_BLOCKS := 12
const MAX_MESSAGE_LENGTH := 80
const SHAPES := ["platform", "sphere", "cylinder"]
const DIRECTIONS := ["north", "east", "south", "west"]
var cubes: Array[Vector3i] = []
var goal: Variant = null
var _shapes: Dictionary = {}
var _scripts: Dictionary = {}
var scripts: Dictionary:
	get:
		return _scripts.duplicate(true)
	set(value):
		set_scripts(value)

func add_cube(cell: Vector3i, shape: String = "cube") -> bool:
	if shape != "cube" and shape not in SHAPES:
		return false
	if cubes.size() >= MAX_OBJECTS or cell == goal or cell in cubes or not _valid(cell):
		return false
	cubes.append(cell)
	if shape != "cube":
		_shapes[_cell_key(cell)] = shape
	return true

func shape_at(cell: Vector3i) -> String:
	return _shapes.get(_cell_key(cell), "cube")

func move_cube(origin: Vector3i, target: Vector3i) -> bool:
	var index := cubes.find(origin)
	if index < 0 or target == goal or target in cubes or not _valid(target):
		return false
	var shape := shape_at(origin)
	_shapes.erase(_cell_key(origin))
	cubes[index] = target
	if shape != "cube":
		_shapes[_cell_key(target)] = shape
	return true

func set_scripts(next: Dictionary) -> bool:
	if not _valid_scripts(next):
		return false
	_scripts = {}
	for event: String in next:
		if not next[event].is_empty():
			_scripts[event] = next[event].duplicate(true)
	return true

func set_goal(cell: Vector3i) -> bool:
	if cell in cubes or cell.y != 0 or absi(cell.x) > GOAL_LIMIT or absi(cell.z) > GOAL_LIMIT:
		return false
	goal = cell
	return true

func remove_cube(cell: Vector3i) -> bool:
	var index := cubes.find(cell)
	if index < 0:
		return false
	cubes.remove_at(index)
	_shapes.erase(_cell_key(cell))
	return true

func save(path: String) -> bool:
	var coordinates := []
	for cell in cubes:
		coordinates.append([cell.x, cell.y, cell.z])
	var temporary := path + ".tmp"
	var output := FileAccess.open(temporary, FileAccess.WRITE)
	if output == null:
		return false
	var scene := {"version": 1, "cubes": coordinates}
	if goal != null:
		scene["version"] = 2
		scene["goal"] = [goal.x, goal.y, goal.z]
	if not _shapes.is_empty() or not _scripts.is_empty():
		scene["version"] = 3
		if not _shapes.is_empty():
			scene["shapes"] = _shapes
		if not _scripts.is_empty():
			scene["scripts"] = _scripts
	output.store_string(JSON.stringify(scene))
	output.flush()
	var write_error := output.get_error()
	output.close()
	if write_error != OK:
		DirAccess.remove_absolute(temporary)
		return false
	var result := DirAccess.rename_absolute(temporary, path)
	if result != OK:
		DirAccess.remove_absolute(temporary)
	return result == OK

func load_scene(path: String) -> bool:
	if not FileAccess.file_exists(path):
		return false
	var parser := JSON.new()
	if parser.parse(FileAccess.get_file_as_string(path)) != OK:
		return false
	var parsed: Variant = parser.data
	if not parsed is Dictionary:
		return false
	var version: Variant = parsed.get("version")
	if not (version is int or version is float) or (version != 1 and version != 2 and version != 3):
		return false
	if version == 3:
		for key: String in parsed:
			if key not in ["version", "cubes", "goal", "shapes", "scripts"]:
				return false
	var values: Variant = parsed.get("cubes")
	if not values is Array or values.size() > MAX_OBJECTS:
		return false
	var loaded: Array[Vector3i] = []
	var occupied: Dictionary = {}
	for xyz: Variant in values:
		var cell: Variant = _parse_cell(xyz, GRID_LIMIT)
		if cell == null or cell in loaded:
			return false
		loaded.append(cell)
		occupied[_cell_key(cell)] = true
	var loaded_goal: Variant = null
	if version == 2 or (version == 3 and parsed.has("goal")):
		loaded_goal = _parse_cell(parsed.get("goal"), GOAL_LIMIT)
		if loaded_goal == null or loaded_goal in loaded:
			return false
	var loaded_shapes: Variant = {}
	var loaded_scripts: Variant = {}
	if version == 3:
		loaded_shapes = parsed.get("shapes", {})
		if not loaded_shapes is Dictionary:
			return false
		for key: String in loaded_shapes:
			var shape: Variant = loaded_shapes[key]
			if not occupied.has(key) or not shape is String or shape not in SHAPES:
				return false
		loaded_scripts = parsed.get("scripts", {})
		if not _valid_scripts(loaded_scripts):
			return false
	# Do not modify the current scene until its replacement is completely validated.
	cubes = loaded
	goal = loaded_goal
	_shapes = loaded_shapes
	set_scripts(loaded_scripts)
	return true

func _parse_cell(xyz: Variant, limit: int) -> Variant:
	if not xyz is Array or xyz.size() != 3:
		return null
	for axis: Variant in xyz:
		if not (axis is float or axis is int) or not is_finite(float(axis)) or absf(float(axis)) > limit or float(axis) != floorf(float(axis)):
			return null
	if xyz[1] != 0:
		return null
	return Vector3i(int(xyz[0]), 0, int(xyz[2]))

func _cell_key(cell: Vector3i) -> String:
	return "%d,%d,%d" % [cell.x, cell.y, cell.z]

func _valid_scripts(value: Variant) -> bool:
	if not value is Dictionary:
		return false
	for event: Variant in value:
		if not event is String or event not in ["start", "goal"]:
			return false
		var blocks: Variant = value[event]
		if not blocks is Array or blocks.size() > MAX_BLOCKS:
			return false
		for block: Variant in blocks:
			if not block is Dictionary:
				return false
			for key: Variant in block:
				if not key is String:
					return false
			var op: Variant = block.get("op")
			if not op is String:
				return false
			if op == "win":
				if event != "start" or block.size() != 1:
					return false
				continue
			var arg: Variant = block.get("arg")
			if block.size() != 2 or not arg is String:
				return false
			match op:
				"move":
					if arg not in DIRECTIONS:
						return false
				"message":
					if arg.length() > MAX_MESSAGE_LENGTH:
						return false
				_:
					return false
	return true

func _valid(cell: Vector3i) -> bool:
	return cell.y == 0 and absi(cell.x) <= GRID_LIMIT and absi(cell.z) <= GRID_LIMIT
