extends SceneTree
const Graph = preload("res://game3d/scene_graph.gd")
const Play = preload("res://game3d/scene_playtest.gd")

func _initialize() -> void:
	call_deferred("_run")

func _run() -> void:
	var graph := Graph.new()
	var person := graph.add_object_at("character", Vector3(1, 0, 0), "Aventureiro")
	var button := graph.add_object_at("hud_button", Vector3.ZERO, "Acao")
	var stick := graph.add_object_at("hud_joystick", Vector3.ZERO, "Direcao")
	if person <= 0 or button <= 0 or stick <= 0:
		return _fail("Authorable scene HUD shapes are missing.")
	var floor_id := graph.add_object_at("plane", Vector3(0, -0.025, 0))
	if floor_id <= 0 or not graph.set_transform(floor_id, Vector3(0, -0.025, 0), Vector3.ZERO, Vector3(16, 1, 16)):
		return _fail("The motion fixture needs an explicitly authored floor.")
	var idle := Play.new()
	if not idle.configure(graph.snapshot()):
		return _fail("Unwired authored HUD preview rejected.")
	root.add_child(idle)
	var body: CharacterBody3D = idle.actor.player
	if body == null or not idle.actor._stick.visible or not idle.actor._jump_button.visible:
		return _fail("Playing must show exactly the authored HUD and character.")
	if idle.actor._jump_button.text != "Acao":
		return _fail("The preview did not use the authored button name.")
	for n in range(30):
		await physics_frame
	var initial := body.position
	idle.actor._jump_button.button_down.emit()
	idle.actor._set_joystick_state(Vector2.RIGHT)
	for n in range(10):
		await physics_frame
	if not body.position.is_equal_approx(initial):
		return _fail("Unwired authored controls moved the character.")
	idle.free()

	var motion := _op("set_velocity", [person, _op("multiply", [_op("joystick_x", [stick]), _number(4)]), _op("get_velocity_y", [person]), _number(0)])
	var lift := _op("set_velocity", [person, _op("get_velocity_x", [person]), _op("add", [_number(4), _number(3)]), _number(0)])
	var jump := _op("if", [_op("is_grounded", [person])])
	jump.body = [lift]
	if not graph.set_program({"update": [motion], "button_press": [jump]}):
		return _fail("Composed program could not be saved.")
	var source := graph.snapshot()
	var unchanged := source.duplicate(true)
	var game := Play.new()
	if not game.configure(source):
		return _fail("Composed program could not enter preview.")
	root.add_child(game)
	body = game.actor.player
	for n in range(30):
		await physics_frame
	if not body.is_on_floor():
		return _fail("Character did not reach the floor.")
	initial = body.position
	game.actor._jump_button.button_down.emit()
	game.actor._set_joystick_state(Vector2.RIGHT)
	for n in range(10):
		await physics_frame
	if body.position.x < initial.x + 0.15 or body.position.y < initial.y + 0.15:
		return _fail("The authored arithmetic/condition did not drive motion and jump.")
	game.actor.restart()
	for n in range(15):
		await physics_frame
	if absf(body.position.x - initial.x) > 0.02 or source != unchanged or graph.snapshot() != unchanged:
		return _fail("Restart leaked input or changed persisted authored data.")
	game.free()
	print("PASS: authored HUD inert without blocks; typed expressions and condition produce motion and jump; restart clears input.")
	quit(0)

func _op(op: String, args: Array) -> Dictionary:
	return {"op": op, "args": args}

func _number(value: float) -> Dictionary:
	return _op("number", [value])

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
