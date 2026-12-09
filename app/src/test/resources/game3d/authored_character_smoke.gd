extends SceneTree

const Graph = preload("res://game3d/scene_graph.gd")
const Play = preload("res://game3d/scene_playtest.gd")
const SPAWN := Vector3(2, 0, 3)

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var graph := Graph.new()
	var game := Play.new()
	if not _start(game, graph.snapshot()):
		return
	if game.actor.get_node_or_null("Player") != null or not _controls(game, false, false):
		return _fail("An empty scene must not create a demo actor or controls.")
	game.free()

	var character := graph.add_object_at("character", SPAWN, "Aventureiro")
	if character <= 0 or graph.add_object_at("character", Vector3.ZERO) != 0:
		return _fail("The scene must own exactly one controllable Character.")
	if not graph.set_transform(character, SPAWN, Vector3(0, 30, 0), Vector3(1.4, 1.2, 0.9)):
		return _fail("Could not author the Character transform.")
	var cube := graph.add_object_at("cube", Vector3(8, 0, 7))
	if cube <= 0:
		return _fail("Could not author a non-Character object for rejection tests.")
	var floor_id := graph.add_object_at("plane", Vector3(0, -0.025, 0))
	if floor_id <= 0 or not graph.set_transform(floor_id, Vector3(0, -0.025, 0), Vector3.ZERO, Vector3(16, 1, 16)):
		return _fail("The motion fixture needs an explicitly authored floor.")
	var base := graph.snapshot()

	# Legacy beta commands can be opened and removed, but never drive the
	# character or create controls in current authored scenes.
	for legacy in [false, true]:
		var typed := {"start": [_op("bind_joystick", [character]), _op("bind_jump", [character])]} if legacy else {}
		if not graph.set_program(typed):
			return _fail("Could not preserve the compatible document.")
		var doc := graph.snapshot()
		var original := doc.duplicate(true)
		game = Play.new()
		if not _start(game, doc):
			return
		var body: CharacterBody3D = game.actor.player
		if body == null or not body.position.is_equal_approx(SPAWN) or not _controls(game, false, false):
			return _fail("Only placed HUD widgets may appear next to an authored character.")
		for n in range(45):
			await physics_frame
		if not body.is_on_floor():
			return _fail("Character never reached the floor.")
		var initial := body.position
		game.actor.request_jump()
		game.actor.set_move_input(Vector2.RIGHT)
		for n in range(12):
			await physics_frame
		if not body.position.is_equal_approx(initial):
			return _fail("Old direct binding changed position or velocity.")
		game.actor.restart()
		if not body.position.is_equal_approx(SPAWN) or not _controls(game, false, false):
			return _fail("Restart must restore authored spawn and not generate widgets.")
		if doc != original or graph.snapshot() != original:
			return _fail("Preview or restart changed the authored document.")
		game.free()

	game = Play.new()
	var bad_target := {"start": [_op("bind_joystick", [cube])]}
	if game.configure(base, bad_target):
		root.add_child(game)
		if not _controls(game, false, false):
			return _fail("Joystick accepted a Cube instead of a Character.")
	elif game.last_error.is_empty():
		return _fail("Rejecting the non-Character target should yield an error.")
	game.free()

	game = Play.new()
	var transactional := base.duplicate(true)
	transactional.program = {"start": [
		_op("bind_joystick", [character]),
		_op("set_xyz", [cube, _number(9), _number(0), _number(7)]),
		_op("set_xyz", [cube, _op("divide", [_number(1), _number(0)]), _number(0), _number(7)])]}
	if not _start(game, transactional):
		return
	if not _controls(game, false, false) or not is_equal_approx(game.renderer.get_node(cube).position.x, 8.0):
		return _fail("A failed start transaction must discard both the staged legacy operation and position change.")
	game.free()
	print("PASS: empty preview, inert legacy controls, invalid target, rollback, restart preserving authored data.")
	quit(0)

func _start(game: Play, document: Dictionary) -> bool:
	if not game.configure(document):
		var error := game.last_error
		game.free()
		_fail("Preview rejected authored test document: " + error)
		return false
	root.add_child(game)
	if not game.loaded:
		_fail("Configured preview did not load.")
		return false
	return true

func _controls(game: Play, joystick: bool, jump: bool) -> bool:
	return game.actor._stick.visible == joystick and game.actor._jump_button.visible == jump

func _op(name: String, args: Array) -> Dictionary:
	return {"op": name, "args": args}

func _number(value: float) -> Dictionary:
	return _op("number", [value])

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
