extends Node3D
## Standalone demo. The editable "blocks" property in demo_3d.tscn is the
## visual-block interchange: {event: String, op: String, value: number}.
## Supported pairs: physics/move (m/s), physics/jump (m/s upward), coin/collect
## (integer points), portal/finish (integer minimum points). Missing blocks
## disable the associated behavior; unknown or duplicate opcodes are rejected.
## The event sender only detects scene interactions; the program determines
## what those interactions actually do.

signal coins_changed(total: int)
signal completed
signal restarted

const SCHEMA := {
	"move": ["physics", 0.1, 12.0, false],
	"jump": ["physics", 0.1, 12.0, false],
	"collect": ["coin", 1.0, 20.0, true],
	"finish": ["portal", 0.0, 20.0, true],
}
const CAMERA_OFFSET := Vector3(0.0, 4.4, 7.3)
const LIFT := Vector3(0.0, 0.45, 0.0)
const GRAVITY := 18.0
const AUTHORED_WIDGET_NAME_LIMIT := 80

@export var blocks: Array[Dictionary] = []
@export var fixture_play := true
@export var playtest_has_goal := false

@onready var player: CharacterBody3D = get_node_or_null("Player") as CharacterBody3D
@onready var coin: Area3D = $Coin
@onready var portal: Area3D = $Portal
@onready var camera: Camera3D = $Camera

var coins := 0
var finished := false
var _program: Dictionary = {}
var _spawn: Vector3
var _move_input := Vector2.ZERO
var _jump_requested := false
var _coin_taken := false
var _hud: Label
var _stick: Control
var _jump_button: Button
var _reset_button: Button
var _touch_id := -1
var _mouse_steering := false
var _authored_camera_anchor: Node3D
var _authored_camera_enabled := false
var _authored_joystick_enabled := false
var _authored_joystick_layout: Dictionary = {}
var _authored_button_enabled := false
var _authored_button_pending := false
var _authored_button_name := "Ação"

func _ready() -> void:
	if not configure_blocks(blocks):
		push_error("Blocos inválidos na cena de demonstração 3D.")
	if is_instance_valid(player):
		_spawn = player.position
		player.floor_snap_length = 0.18
	coin.body_entered.connect(_on_coin_entered)
	portal.body_entered.connect(_on_portal_entered)
	_create_hud()
	if not fixture_play:
		coin.monitoring = false
		portal.monitoring = playtest_has_goal and is_instance_valid(player)
		portal.visible = playtest_has_goal
	restart()

## Replaces the program only if every record is valid.
func configure_blocks(records: Array) -> bool:
	if records.size() > SCHEMA.size():
		return false
	var next: Dictionary = {}
	var saved: Array[Dictionary] = []
	for record: Variant in records:
		if not record is Dictionary or record.size() != 3:
			return false
		var op: Variant = record.get("op")
		var value: Variant = record.get("value")
		if not op is String or not SCHEMA.has(op) or next.has(op):
			return false
		var rule: Array = SCHEMA[op]
		if record.get("event") != rule[0] or (not value is float and not value is int):
			return false
		if not is_finite(float(value)) or value < rule[1] or value > rule[2]:
			return false
		if rule[3] and float(value) != floorf(float(value)):
			return false
		next[op] = float(value)
		saved.append(record.duplicate(true))
	_program = next
	blocks = saved
	return true

## Keep the original Camera3D and apply the selected anchor pose without
## modifying the authored transform. Zero offset retains fixed framing.
func configure_authored_camera(anchor: Node3D, offset := Vector3.ZERO) -> void:
	if fixture_play:
		return
	var was_authored := _authored_camera_enabled
	_authored_camera_anchor = anchor
	_authored_camera_enabled = is_instance_valid(anchor)
	if _authored_camera_enabled:
		sync_authored_camera(offset)
	elif was_authored:
		_reset_fallback_camera()

func sync_authored_camera(offset := Vector3.ZERO) -> void:
	if not fixture_play and is_instance_valid(camera) and is_instance_valid(_authored_camera_anchor):
		var pose := _authored_camera_anchor.global_transform.orthonormalized()
		pose.origin += offset
		if pose.is_finite():
			camera.global_transform = pose

func _reset_fallback_camera() -> void:
	var focus := player.position if is_instance_valid(player) else Vector3.ZERO
	camera.position = focus + CAMERA_OFFSET
	camera.look_at(focus + LIFT)

## Authored HUD widgets report input only. Visual blocks decide how to use it.
func configure_authored_hud(joystick: bool, button: bool, button_name: String = "Ação") -> void:
	if fixture_play:
		return
	_authored_joystick_enabled = joystick
	_authored_button_enabled = button
	var name_clean := button_name.strip_edges().left(AUTHORED_WIDGET_NAME_LIMIT)
	_authored_button_name = name_clean if not name_clean.is_empty() else "Ação"
	if not joystick:
		_release_joystick()
	if not button:
		_authored_button_pending = false
	_update_hud_visibility()

func configure_authored_joystick_layout(box: Dictionary) -> void:
	if fixture_play:
		return
	_authored_joystick_layout = box.duplicate()
	_release_joystick()
	_apply_joystick_layout()

func authored_joystick() -> Vector2:
	return _move_input if not fixture_play and _authored_joystick_enabled else Vector2.ZERO

func consume_authored_button() -> bool:
	var pressed := not fixture_play and _authored_button_enabled and _authored_button_pending
	_authored_button_pending = false
	return pressed

func _update_hud_visibility() -> void:
	if is_instance_valid(_stick):
		_stick.visible = is_instance_valid(player) if fixture_play else _authored_joystick_enabled
	if is_instance_valid(_jump_button):
		_jump_button.visible = is_instance_valid(player) if fixture_play else _authored_button_enabled
		_jump_button.text = "Pular" if fixture_play else _authored_button_name

func _set_joystick_state(value: Vector2) -> void:
	_move_input = value.limit_length()
	if is_instance_valid(_stick):
		_stick.queue_redraw()

func set_move_input(value: Vector2) -> void:
	if fixture_play and is_instance_valid(player):
		_set_joystick_state(value)

func request_jump() -> void:
	if fixture_play and is_instance_valid(player):
		_jump_requested = true

func _on_hud_button_down() -> void:
	if fixture_play:
		request_jump()
	elif _authored_button_enabled and _jump_button.is_visible_in_tree():
		_authored_button_pending = true

func restart() -> void:
	if is_instance_valid(player):
		player.position = _spawn
		player.velocity = Vector3.ZERO
	_release_joystick()
	_jump_requested = false
	_authored_button_pending = false
	_coin_taken = false
	coins = 0
	finished = false
	coin.visible = fixture_play
	if is_instance_valid(_authored_camera_anchor):
		sync_authored_camera()
	else:
		_reset_fallback_camera()
	coins_changed.emit(coins)
	_set_status("Pegue a moeda e atravesse o portal." if fixture_play else ("Encontre a chegada." if playtest_has_goal else "Prévia da sua cena."))
	restarted.emit()

func _physics_process(delta: float) -> void:
	if not is_instance_valid(player):
		return
	if fixture_play:
		var direction := _move_input
		if direction.is_zero_approx():
			direction = Input.get_vector("ui_left", "ui_right", "ui_up", "ui_down")
		var speed: float = _program.get("move", 0.0) if not finished else 0.0
		player.velocity.x = direction.x * speed
		player.velocity.z = direction.y * speed
	if not player.is_on_floor():
		player.velocity.y -= GRAVITY * delta
	if fixture_play and _jump_requested and player.is_on_floor() and not finished and _program.has("jump"):
		player.velocity.y = _program.jump
	_jump_requested = false
	player.move_and_slide()
	if fixture_play and player.position.y < -5.0:
		restart()
	if not is_instance_valid(_authored_camera_anchor):
		camera.position = camera.position.lerp(player.position + CAMERA_OFFSET, 1.0 - exp(-9.0 * delta))
		camera.look_at(player.position + LIFT)

func _on_coin_entered(body: Node3D) -> void:
	if body != player or _coin_taken or finished or not _program.has("collect"):
		return
	_coin_taken = true
	coins += int(_program.collect)
	coin.hide()
	coins_changed.emit(coins)
	_set_status("Moeda coletada. Agora entre no portal.")

func _on_portal_entered(body: Node3D) -> void:
	if body != player or finished or not _program.has("finish"):
		return
	var required := int(_program.finish)
	if coins < required:
		_set_status("O portal precisa de %d moeda(s)." % required)
		return
	finished = true
	set_move_input(Vector2.ZERO)
	_set_status("Você encontrou a saída! Toque em Reiniciar para jogar de novo.")
	completed.emit()

func show_program_message(value: String) -> void:
	_set_status(value)

func finish_from_block() -> void:
	if not finished:
		finished = true
		set_move_input(Vector2.ZERO)
		_set_status("Vitória!")

func _set_status(value: String) -> void:
	if is_instance_valid(_hud):
		_hud.text = "Moedas: %d  |  %s" % [coins, value] if fixture_play else value

func _create_hud() -> void:
	var overlay := CanvasLayer.new()
	add_child(overlay)
	var layout := Control.new()
	overlay.add_child(layout)
	layout.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	layout.mouse_filter = Control.MOUSE_FILTER_IGNORE
	var margin := 16.0
	_hud = Label.new()
	layout.add_child(_hud)
	_hud.set_anchors_and_offsets_preset(Control.PRESET_TOP_WIDE)
	_hud.offset_left = margin
	_hud.offset_right = -margin
	_hud.offset_top = margin
	_hud.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	_hud.add_theme_color_override("font_shadow_color", Color.BLACK)
	_hud.add_theme_constant_override("shadow_offset_x", 2)
	_hud.add_theme_constant_override("shadow_offset_y", 2)
	_stick = Control.new()
	layout.add_child(_stick)
	_apply_joystick_layout()
	_stick.mouse_filter = Control.MOUSE_FILTER_IGNORE
	_stick.draw.connect(_draw_joystick)
	_stick.resized.connect(_stick.queue_redraw)

	var actions := VBoxContainer.new()
	layout.add_child(actions)
	actions.set_anchors_and_offsets_preset(Control.PRESET_BOTTOM_RIGHT)
	actions.offset_left = -134
	actions.offset_top = -128
	actions.offset_right = -margin
	actions.offset_bottom = -margin
	actions.mouse_filter = Control.MOUSE_FILTER_IGNORE
	_reset_button = Button.new()
	_reset_button.text = "Reiniciar"
	_reset_button.custom_minimum_size.y = 42
	_reset_button.focus_mode = Control.FOCUS_NONE
	actions.add_child(_reset_button)
	_reset_button.pressed.connect(restart)
	_jump_button = Button.new()
	_jump_button.custom_minimum_size.y = 52
	_jump_button.focus_mode = Control.FOCUS_NONE
	actions.add_child(_jump_button)
	_jump_button.button_down.connect(_on_hud_button_down)
	_update_hud_visibility()

## The demo and pre-layout projects retain their original dock.
func _apply_joystick_layout() -> void:
	if not is_instance_valid(_stick):
		return
	if fixture_play or _authored_joystick_layout.is_empty():
		_stick.set_anchors_and_offsets_preset(Control.PRESET_BOTTOM_LEFT)
		_stick.offset_left = 16.0
		_stick.offset_top = -132.0
		_stick.offset_right = 132.0
		_stick.offset_bottom = -16.0
		return
	var box := _authored_joystick_layout
	_stick.anchor_left = float(box.x) / 1000.0
	_stick.anchor_top = float(box.y) / 1000.0
	_stick.anchor_right = float(box.x + box.width) / 1000.0
	_stick.anchor_bottom = float(box.y + box.height) / 1000.0
	_stick.offset_left = 0
	_stick.offset_top = 0
	_stick.offset_right = 0
	_stick.offset_bottom = 0

func _draw_joystick() -> void:
	var center := _stick.size * 0.5
	var radius := minf(center.x, center.y) - 4.0
	if radius <= 0.0:
		return
	_stick.draw_circle(center, radius, Color(0.10, 0.16, 0.24, 0.72), true, -1, true)
	_stick.draw_arc(center, radius, 0.0, TAU, 40, Color("#accdff"), 2.0, true)
	_stick.draw_circle(center + _move_input * radius * 0.66, radius * 0.32, Color("#a4c6fa"), true, -1, true)

func _unhandled_input(event: InputEvent) -> void:
	if event.is_action_pressed("ui_accept", false):
		request_jump()

## Keep the raw touch joystick independent from the action finger. Some
## hosts deliver a mouse pointer instead; its capture must never steal touch.
func _input(event: InputEvent) -> void:
	if not is_instance_valid(_stick):
		return
	if event is InputEventScreenTouch:
		if event.pressed and _is_hit(_jump_button, event.position):
			_on_hud_button_down()
		elif event.pressed and _is_hit(_reset_button, event.position):
			restart()
		elif event.pressed and not _mouse_steering and _touch_id == -1 and _is_stick_hit(event.position):
			_touch_id = event.index
			_move_stick(event.position)
		elif not event.pressed and event.index == _touch_id:
			_release_joystick()
		else:
			return
	elif event is InputEventScreenDrag and event.index == _touch_id:
		_move_stick(event.position)
	elif event is InputEventMouseButton and event.button_index == MOUSE_BUTTON_LEFT:
		var hits_button := _is_hit(_jump_button, event.position)
		var hits_stick := _is_stick_hit(event.position)
		if event.device == InputEvent.DEVICE_ID_EMULATION:
			# Touch already handled these widgets. Do not drive a second control
			# path or let a touch-emulated mouse replay the action into GUI Button.
			if not hits_button and not hits_stick:
				return
		elif _touch_id != -1:
			return
		elif not event.pressed and _mouse_steering:
			_release_joystick()
		elif event.pressed and hits_button and not _mouse_steering:
			_on_hud_button_down()
		elif event.pressed and hits_stick and not _mouse_steering:
			_mouse_steering = true
			_move_stick(event.position)
		else:
			return
	elif event is InputEventMouseMotion and _mouse_steering and event.device != InputEvent.DEVICE_ID_EMULATION:
		if event.button_mask & MOUSE_BUTTON_MASK_LEFT:
			_move_stick(event.position)
		else:
			_release_joystick()
	else:
		return
	get_viewport().set_input_as_handled()

func _is_hit(control: Control, point: Vector2) -> bool:
	return control.is_visible_in_tree() and control.get_global_rect().has_point(point)

func _is_stick_hit(point: Vector2) -> bool:
	if not _is_hit(_stick, point):
		return false
	if fixture_play or _authored_joystick_layout.is_empty():
		return true
	# Touches in the extra space of a wide or tall rectangle belong to the game.
	var radius := minf(_stick.size.x, _stick.size.y) * 0.5
	return point.distance_squared_to(_stick.get_global_rect().get_center()) <= radius * radius

func _release_joystick() -> void:
	_touch_id = -1
	_mouse_steering = false
	_set_joystick_state(Vector2.ZERO)

func _move_stick(screen_position: Vector2) -> void:
	if not _stick.is_visible_in_tree():
		return
	var diameter := minf(_stick.size.x, _stick.size.y)
	if diameter <= 0.0:
		return
	var axis := (screen_position - _stick.get_global_rect().get_center()) / (diameter * 0.43)
	_set_joystick_state(axis if axis.length() >= 0.1 else Vector2.ZERO)
