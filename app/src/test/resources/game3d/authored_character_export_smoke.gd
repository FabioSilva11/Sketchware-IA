extends SceneTree

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var entry: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	var host := entry.instantiate()
	root.add_child(host)
	await process_frame
	var runner = host.get_node("SceneRunner")
	if runner.runtime == null or is_instance_valid(runner.runtime.actor.player) or not _controls(runner.runtime.actor, false):
		return _fail("The exported startup scene must be blank, with no actor or widgets.")
	if not runner.switch_scene(2):
		return _fail("Could not load the exported unprogrammed scene: " + runner.last_error)
	var actor = runner.runtime.actor
	if not _character_ok(actor) or not _controls(actor, true) or actor._jump_button.text != "Impulso":
		return _fail("The export must preserve the Character and named HUD widgets without requiring a program.")
	for frame in range(30):
		await physics_frame
	if not actor.player.is_on_floor():
		return _fail("The unprogrammed Character must still settle on the ground.")
	var start: Vector3 = actor.player.position
	actor._jump_button.button_down.emit()
	actor._move_stick(actor._stick.get_global_rect().get_center() + Vector2(30, 0))
	for frame in range(8):
		await physics_frame
	if not actor.player.position.is_equal_approx(start):
		return _fail("Unprogrammed HUD widgets must never move the Character.")

	if not runner.switch_scene(3):
		return _fail("Could not load the exported composed scene: " + runner.last_error)
	actor = runner.runtime.actor
	if not _character_ok(actor) or not _controls(actor, true) or actor._jump_button.text != "Impulso":
		return _fail("The composed program must preserve the original actor and HUD layout.")
	for frame in range(30):
		await physics_frame
	if not actor.player.is_on_floor():
		return _fail("The composed Character must settle on the ground.")
	start = actor.player.position
	actor._move_stick(actor._stick.get_global_rect().get_center() + Vector2(30, 0))
	actor._jump_button.button_down.emit()
	for frame in range(8):
		await physics_frame
	var displacement: Vector3 = actor.player.position - start
	if displacement.y < 0.4 or absf(displacement.x) > 0.02 or absf(displacement.z) > 0.02:
		return _fail("Composed button + floor + arithmetic blocks must jump without enabling joystick movement.")
	for frame in range(90):
		await physics_frame
	if not actor.player.is_on_floor():
		return _fail("One button press must not repeat the jump after landing.")
	if not runner.switch_scene(1) or is_instance_valid(runner.runtime.actor.player) or not _controls(runner.runtime.actor, false):
		return _fail("Switching back to the empty scene must discard the actor and HUD.")
	var standalone: PackedScene = load("res://game3d/demo_3d.tscn")
	var demo := standalone.instantiate()
	root.add_child(demo)
	if not is_instance_valid(demo.player) or not _controls(demo, true) or demo._jump_button.text != "Pular":
		return _fail("The standalone demo must still contain the original fixture and controls.")
	print("PASS: Java ZIP launches blank, authored HUD is inert without blocks, and a composed exported program jumps.")
	quit(0)

func _character_ok(actor: Node) -> bool:
	return is_instance_valid(actor.player) and actor.player.position.is_equal_approx(Vector3(2, 0, 3))

func _controls(actor: Node, expected: bool) -> bool:
	return actor._stick.visible == expected and actor._jump_button.visible == expected

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
