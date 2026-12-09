extends SceneTree
const DEMO := preload("res://game3d/demo_3d.tscn")
var failures := 0

func _initialize() -> void:
	_run.call_deferred()

func _run() -> void:
	var play = DEMO.instantiate()
	play.fixture_play = false
	root.add_child(play)
	play.configure_authored_hud(true, true)
	await process_frame
	var center: Vector2 = play._stick.get_global_rect().get_center()
	var button: Vector2 = play._jump_button.get_global_rect().get_center()

	root.push_input(_touch(3, center + Vector2(30, 0), true), true)
	_expect(play.authored_joystick().x > 0.2, "Viewport routes touch input to the joystick")
	root.push_input(_mouse_button(center + Vector2(-30, 0), true, InputEvent.DEVICE_ID_EMULATION), true)
	_expect(play.authored_joystick().x > 0.2, "Emulated mouse cannot steal a real joystick touch")
	root.push_input(_touch(6, button, true), true)
	_expect(play.consume_authored_button() and not play.consume_authored_button(), "A different finger can press the action once while steering")
	root.push_input(_touch(6, button, false), true)
	root.push_input(_touch(3, center, false), true)
	_expect(play.authored_joystick().is_zero_approx(), "Touch release centers the joystick")

	root.push_input(_mouse_button(center + Vector2(30, 0), true), true)
	_expect(play.authored_joystick().x > 0.2, "Viewport routes genuine pointer down to the joystick")
	var drag := InputEventMouseMotion.new()
	drag.position = center + Vector2(-36, 0)
	drag.button_mask = MOUSE_BUTTON_MASK_LEFT
	root.push_input(drag, true)
	_expect(play.authored_joystick().x < -0.2, "Viewport routes genuine pointer motion to captured joystick")
	root.push_input(_touch(3, center + Vector2(30, 0), true), true)
	_expect(play.authored_joystick().x < -0.2, "Unrelated touch cannot steal a live mouse joystick")
	root.push_input(_mouse_button(center + Vector2(-36, 0), false), true)
	_expect(play.authored_joystick().is_zero_approx(), "Mouse release centers the joystick")
	root.push_input(_mouse_button(button, true), true)
	_expect(play.consume_authored_button() and not play.consume_authored_button(), "Native Button GUI registers one genuine mouse click")
	root.push_input(_mouse_button(button, false), true)
	_expect(not play.consume_authored_button(), "Mouse release does not emit a second button edge")
	play.free()
	print("Authored HUD viewport dispatch: ", failures, " failure(s)")
	quit(int(failures > 0))

func _touch(pointer: int, point: Vector2, pressed: bool) -> InputEventScreenTouch:
	var event := InputEventScreenTouch.new()
	event.index = pointer
	event.position = point
	event.pressed = pressed
	return event

func _mouse_button(point: Vector2, pressed: bool, device: int = 0) -> InputEventMouseButton:
	var event := InputEventMouseButton.new()
	event.device = device
	event.position = point
	event.button_index = MOUSE_BUTTON_LEFT
	event.pressed = pressed
	return event

func _expect(ok: bool, label: String) -> void:
	if not ok:
		failures += 1
		printerr("FAIL: ", label)
