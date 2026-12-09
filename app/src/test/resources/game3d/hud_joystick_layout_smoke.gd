extends SceneTree
const Graph = preload("res://game3d/scene_graph.gd")
const Play = preload("res://game3d/scene_playtest.gd")

func _initialize() -> void:
	call_deferred("_run")

func _run() -> void:
	var graph := Graph.new()
	var joystick := graph.add_object("hud_joystick")
	var spec := {"x":240,"y":310,"width":320,"height":260}
	if joystick <= 0 or not graph.update_object(joystick, {"hud_joystick":spec}):
		return _fail("Joystick screen rectangle must be writable.")
	var saved := graph.snapshot()
	var invalid := spec.duplicate()
	invalid.width = 960
	if graph.update_object(joystick, {"hud_joystick":invalid}) or graph.snapshot() != saved:
		return _fail("Invalid rectangle must not change the document.")
	var legacy := saved.duplicate(true)
	legacy.objects[0].erase("hud_joystick")
	var port := SubViewport.new()
	port.size = Vector2i(600,400)
	root.add_child(port)
	var game := Play.new()
	if not game.configure(saved):
		return _fail("Layout document must load in the real runtime.")
	port.add_child(game)
	await process_frame
	await process_frame
	var control := game.actor._stick as Control
	if not control.visible or not control.position.is_equal_approx(Vector2(144,124)) or not control.size.is_equal_approx(Vector2(192,104)):
		return _fail("Normalized HUD anchors must drive the actual joystick control.")
	if game.actor.authored_joystick() != Vector2.ZERO or game.actor.player != null:
		return _fail("Placing a joystick must create neither an actor nor connections.")
	var center := control.get_global_rect().get_center()
	var down := InputEventScreenTouch.new()
	down.index = 3
	down.pressed = true
	down.position = center + Vector2(0,38)
	port.push_input(down)
	if not is_equal_approx(game.actor.authored_joystick().y, 38.0 / (104.0 * 0.43)):
		return _fail("Input uses the rendered joystick's shorter axis.")
	down.pressed = false
	port.push_input(down)
	if game.actor.authored_joystick() != Vector2.ZERO:
		return _fail("Releasing a touch restores zero.")
	port.size = Vector2i(400,600)
	await process_frame
	await process_frame
	if not control.position.is_equal_approx(Vector2(96,186)) or not control.size.is_equal_approx(Vector2(128,156)):
		return _fail("Anchors must continue to work with another aspect ratio.")
	port.remove_child(game)
	game.free()
	var old := Play.new()
	if not old.configure(legacy):
		return _fail("Older layouts without an authored position still load.")
	port.add_child(old)
	await process_frame
	await process_frame
	if not old.actor._stick.position.is_equal_approx(Vector2(16,468)) or not old.actor._stick.size.is_equal_approx(Vector2(116,116)):
		return _fail("The old dock must keep original placement and dimensions.")
	print("PASS: Joystick normalized bounds, touch, rotation, manual bindings, and legacy dock.")
	quit()

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
