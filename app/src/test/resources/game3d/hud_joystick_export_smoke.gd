extends SceneTree

func _initialize() -> void:
	call_deferred("_run")

func _run() -> void:
	var main := load(ProjectSettings.get_setting("application/run/main_scene")) as PackedScene
	if main == null:
		return _fail("Cannot load the actual ZIP entry point.")
	var standalone := main.instantiate()
	root.add_child(standalone)
	await process_frame
	await process_frame
	var actor: Node
	for node in standalone.find_children("*", "Node", true, false):
		if node.has_method("authored_joystick"):
			actor = node
			break
	if actor == null or not actor._stick.visible:
		return _fail("The Java-exported project must show the authored joystick.")
	var stick := actor._stick as Control
	if not is_equal_approx(stick.anchor_left, 0.191) or not is_equal_approx(stick.anchor_top, 0.400) 			or not is_equal_approx(stick.anchor_right, 0.451) or not is_equal_approx(stick.anchor_bottom, 0.640):
		return _fail("The game loaded from the Java ZIP must preserve all four anchors.")
	if actor.player != null or actor.authored_joystick() != Vector2.ZERO:
		return _fail("The exported joystick cannot connect inputs or create a character.")
	print("PASS: Java-produced ZIP preserves the joystick position through the actual Godot entry point.")
	quit()

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
