extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")

func _initialize() -> void:
	var graph := Graph.new()
	var cube := graph.add_object_at("cube", Vector3.ZERO)
	if cube <= 0:
		return _fail("Could not add a non-Character target.")
	var unrelated := {"start": [{"op": "set_xyz", "args": [cube, _number(1), _number(2), _number(3)]}]}
	if not graph.set_program(unrelated):
		return _fail("Programs without character bindings must still target ordinary objects.")
	var baseline := graph.snapshot()
	if graph.set_program({"start": [_bind("bind_joystick", cube)]}) or graph.snapshot() != baseline:
		return _fail("A joystick binding without a Character must be rejected without changing the program.")

	var character := graph.add_object_at("character", Vector3.ZERO)
	if character <= 0:
		return _fail("Could not add the authored Character.")
	var valid := {"start": [_branch(character, character)]}
	if not graph.set_program(valid):
		return _fail("Valid Character bindings in both if branches, including nested repeat, must persist.")
	var persisted := graph.snapshot()
	for invalid: Dictionary in [
		{"update": [_bind("bind_joystick", cube)]},
		{"start": [_branch(cube, character)]},
		{"start": [_branch(character, cube)]},
	]:
		if graph.set_program(invalid) or graph.snapshot() != persisted:
			return _fail("A wrong target anywhere in the statement tree must be rejected atomically.")
		var document := persisted.duplicate(true)
		document.program = invalid
		if graph.load_snapshot(document) or graph.snapshot() != persisted:
			return _fail("Loading an invalid detached snapshot must not import wrong bindings.")
	var reopened := Graph.new()
	if not reopened.load_snapshot(persisted) or reopened.snapshot() != persisted:
		return _fail("The valid graph and its bindings did not round-trip.")
	print("PASS: only the authored Character can be bound, even in nested branches.")
	quit(0)

func _branch(body_target: int, else_target: int) -> Dictionary:
	return {"op": "if", "args": [{"op": "boolean", "args": [true]}],
		"body": [_bind("bind_joystick", body_target)],
		"else": [{"op": "repeat", "args": [_number(1)], "body": [_bind("bind_jump", else_target)]}]}

func _bind(op: String, id: int) -> Dictionary:
	return {"op": op, "args": [id]}

func _number(value: float) -> Dictionary:
	return {"op": "number", "args": [value]}

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
