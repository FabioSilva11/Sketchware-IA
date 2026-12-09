extends SceneTree
const DEMO := preload("res://game3d/demo_3d.tscn")
var failures := 0

func _initialize() -> void:
	_run.call_deferred()

func _run() -> void:
	var fixture = DEMO.instantiate()
	root.add_child(fixture)
	_expect(fixture._stick.visible and fixture._jump_button.visible and fixture._jump_button.text == "Pular", "Standalone fixture still has movement and jump HUD")
	fixture.set_move_input(Vector2.RIGHT)
	fixture._physics_process(0.01)
	_expect(fixture.player.velocity.x > 0.0, "Standalone fixture still moves via its own input")
	fixture.free()

	var play = DEMO.instantiate()
	play.fixture_play = false
	root.add_child(play)
	_expect(not play._stick.visible and not play._jump_button.visible, "Authored HUD is empty until widgets are placed")
	if not play.has_method("configure_authored_hud") or not play.has_method("consume_authored_button"):
		_expect(false, "Authored HUD must expose joystick axes and a consumable button edge")
		quit(1)
		return
	play.configure_authored_hud(true, true)
	_expect(play._stick.visible and play._jump_button.visible and play._jump_button.text == "Ação", "Placed widgets are visible and the button is generic")
	if play.get_method_list().filter(func(m): return m.name == "configure_authored_hud")[0].args.size() != 3:
		_expect(false, "Authored button supports its editor name")
		quit(1)
		return
	play.call("configure_authored_hud", true, true, "Interagir")
	_expect(play._jump_button.text == "Interagir", "Authored menu name reaches displayed button")
	play.call("configure_authored_hud", true, true, "A".repeat(81))
	_expect(play._jump_button.text.length() == 80, "Authored button name respects the graph length limit")
	play.player.position = Vector3(0, 2, 0)
	play.player.velocity = Vector3(2, 0, 3)
	play._move_stick(play._stick.get_global_rect().get_center() + Vector2(35, -15))
	play._jump_button.button_down.emit()
	_expect(play.authored_joystick().x > 0.0 and play.authored_joystick().y < 0.0, "Joystick exposes both signed axes")
	_expect(play.consume_authored_button() and not play.consume_authored_button(), "Button edge is consumed once")
	play._jump_button.button_down.emit()
	Input.action_press("ui_right")
	play._physics_process(0.01)
	Input.action_release("ui_right")
	_expect(is_equal_approx(play.player.velocity.x, 2.0) and is_equal_approx(play.player.velocity.z, 3.0), "Authored input does not replace block-written horizontal velocity")
	_expect(play.player.velocity.y < 0.0, "Authored gravity remains active")
	play.restart()
	_expect(play._stick.visible and play._jump_button.visible and play.authored_joystick().is_zero_approx() and not play.consume_authored_button(), "Restart retains widgets and clears controls")
	play.configure_authored_hud(false, false)
	play._move_stick(play._stick.get_global_rect().get_center() + Vector2(35, -15))
	play._jump_button.button_down.emit()
	_expect(play.authored_joystick().is_zero_approx() and not play.consume_authored_button(), "Hidden HUD cannot emit input")
	play.free()
	print("Authored HUD smoke: ", failures, " failure(s)")
	quit(int(failures > 0))

func _expect(value: bool, message: String) -> void:
	if not value:
		failures += 1
		printerr("FAIL: ", message)
