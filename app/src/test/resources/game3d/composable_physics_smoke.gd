extends SceneTree

const Program := preload("res://game3d/scene_block_program.gd")
var actor := CharacterBody3D.new()
var obstacle := Node3D.new()
var reads := {}
var frame := {"joystick_x": 0.5, "joystick_y": -0.25, "button_pressed": false}

func _initialize() -> void:
	call_deferred("_run")

func _run() -> void:
	root.add_child(actor)
	root.add_child(obstacle)
	var run: Variant = Program.new()
	var doc := {"update": [
		_op("set_velocity", [1, _op("multiply", [_op("joystick_x", [21]), _n(8)]), _op("get_velocity_y", [1]), _op("joystick_y", [21])]),
		_op("set_xyz", [2, _n(5), _n(0), _n(0)]),
		_op("set_var", ["axis", _op("joystick_x", [21])]),
		{"op": "if", "args": [_op("button_pressed", [22])], "body": [
			_op("set_velocity", [1, _op("get_velocity_x", [1]), _n(7), _op("get_velocity_z", [1])])]},
		{"op": "if", "args": [_op("is_grounded", [1])], "body": [_op("set_velocity", [1, _n(99), _n(99), _n(99)])]},
	]}
	if run.canonical_schema(doc, func(id: int) -> bool: return id in [1, 2, 21, 22]) == null:
		return _fail("Primitive velocity, ground state and input schema unavailable.")
	if not run.configure(doc, _resolve, 0, _input):
		return _fail("Could not configure authored controls: " + run.last_error)
	actor.velocity = Vector3(0, -2, 0)
	if not run.run_event("update") or actor.velocity != Vector3(4, -2, -0.25):
		return _fail("Joystick arithmetic and preserved fall velocity incorrect.")
	if reads.get("joystick_x") != 1 or run.get_variable("axis") != 0.5:
		return _fail("Repeated axis reads must share the same event sample.")
	frame.button_pressed = true
	if not run.run_event("update") or actor.velocity != Vector3(4, 7, -0.25):
		return _fail("Press branch failed to read staged axes and set explicit vertical velocity.")
	frame.button_pressed = 0
	actor.velocity = Vector3.ONE
	obstacle.position = Vector3.ZERO
	frame.joystick_x = 0.25
	if run.run_event("update") or actor.velocity != Vector3.ONE or obstacle.position != Vector3.ZERO or run.get_variable("axis") != 0.5:
		return _fail("A malformed button result must roll back staged velocity.")
	frame.button_pressed = false
	for invalid: Variant in [false, INF, 1.5]:
		frame.joystick_x = invalid
		if run.run_event("update") or actor.velocity != Vector3.ONE:
			return _fail("A malformed joystick result must not mutate the actor.")
	var bad := {"update": [_op("set_velocity", [2, _n(1), _n(2), _n(3)])]}
	if run.configure(bad, _resolve, 0, _input):
		return _fail("Non-CharacterBody3D physics target accepted.")
	if not run.configure(doc, _resolve) or run.run_event("update"):
		return _fail("Input reporters must reject execution without a live input reader.")
	print("PASS: composable input and CharacterBody3D physics, staged reads, rollback, strict inputs and wrong target rejection.")
	quit(0)

func _resolve(id: int) -> Node3D:
	if id == 1:
		return actor
	if id == 2:
		return obstacle
	return null

func _input(op: String, id: int) -> Variant:
	reads[op] = int(reads.get(op, 0)) + 1
	return frame.get(op) if id == (22 if op == "button_pressed" else 21) else null

func _op(op: String, args: Array) -> Dictionary:
	return {"op": op, "args": args}

func _n(value: float) -> Dictionary:
	return _op("number", [value])

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
