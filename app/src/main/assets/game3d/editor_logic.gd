extends RefCounted
## Visual block editor for the two scene events. Scripts are data, never code.

const MAX_BLOCKS := 12
const DIRECTIONS := ["north", "east", "south", "west"]
const DIRECTION_LABELS := ["Norte", "Leste", "Sul", "Oeste"]
const EVENT_NAMES := {"start": "Ao iniciar", "goal": "Ao chegar"}
const OPS := {
	"move": ["Movimento", "Mover jogador", Color("#d7eaff"), Color("#124979")],
	"message": ["Aparência", "Mostrar mensagem", Color("#eddefe"), Color("#583182")],
	"win": ["Controle", "Concluir jogo", Color("#ffe8ad"), Color("#67430c")],
}
const INK := Color("#202137")
const MUTED := Color("#535771")
const ACCENT := Color("#563cbb")
const SOFT := Color("#eee9ff")
const BORDER := Color("#dcd8ee")
const WHITE := Color("#ffffff")


class TouchSurface extends VBoxContainer:
	var sources: Dictionary = {}
	var target: Control
	var add: Callable
	var show_drag: Callable
	var touch_id := -1
	var operation := ""
	var origin := Vector2.ZERO
	var dragging := false

	func _input(event: InputEvent) -> void:
		if not is_visible_in_tree():
			touch_id = -1
			dragging = false
			return
		if event is InputEventScreenTouch:
			if event.pressed and touch_id == -1:
				for op in sources:
					var button: Button = sources[op]
					if not button.disabled and button.is_visible_in_tree() and _hit(button, event.position):
						touch_id = event.index
						operation = op
						origin = event.position
						dragging = false
						get_viewport().set_input_as_handled()
						return
			elif not event.pressed and touch_id == event.index:
				get_viewport().set_input_as_handled()
				var control: Control = target if dragging else sources.get(operation)
				var should_add: bool = not event.canceled and is_instance_valid(control) and _hit(control, event.position)
				var selected := operation
				touch_id = -1
				dragging = false
				show_drag.call(false)
				if should_add:
					add.call(selected)
		elif event is InputEventScreenDrag and event.index == touch_id:
			get_viewport().set_input_as_handled()
			if not dragging and event.position.distance_to(origin) >= 12:
				dragging = true
				show_drag.call(true)

	func _hit(control: Control, global_position: Vector2) -> bool:
		var local_position := control.get_global_transform_with_canvas().affine_inverse() * global_position
		return Rect2(Vector2.ZERO, control.size).has_point(local_position)


class DropZone extends PanelContainer:
	var allowed: Callable
	var on_drop: Callable
	var source_id: int

	func _can_drop_data(_position: Vector2, data: Variant) -> bool:
		return data is Dictionary and data.get("source", 0) == source_id and allowed.call(str(data.get("op", "")))

	func _drop_data(position: Vector2, data: Variant) -> void:
		if _can_drop_data(position, data):
			on_drop.call(str(data["op"]))


var _view: TouchSurface
var _scripts: Dictionary
var _changed: Callable
var _back_to_scene: Callable
var _event := ""
var _drop: DropZone
var _drop_text: Label
var _sequence_scroll: ScrollContainer


func render(parent: VBoxContainer, scripts: Dictionary, changed: Callable, back_to_scene := Callable()) -> void:
	_scripts = scripts.duplicate(true)
	_changed = changed
	_back_to_scene = back_to_scene
	_event = ""
	if is_instance_valid(_view):
		if _view.get_parent() != null:
			_view.get_parent().remove_child(_view)
		_view.queue_free()
	_view = TouchSurface.new()
	_view.name = "VisualLogic"
	_view.size_flags_vertical = Control.SIZE_EXPAND_FILL
	_view.add_theme_constant_override("separation", 10)
	_view.add = _insert
	_view.show_drag = _highlight_drop
	parent.add_child(_view)
	_draw()


func _draw(scroll_to_end := false) -> void:
	var old_scroll := 0
	if is_instance_valid(_sequence_scroll):
		old_scroll = _sequence_scroll.scroll_vertical
	_sequence_scroll = null
	_view.sources.clear()
	_view.target = null
	_drop = null
	_drop_text = null
	for child in _view.get_children():
		_view.remove_child(child)
		child.queue_free()
	if _event.is_empty():
		_draw_event_list()
	else:
		_draw_event_editor()
		_sequence_scroll.set_deferred("scroll_vertical", 10000 if scroll_to_end else old_scroll)


func _draw_event_list() -> void:
	_label(_view, "Eventos da cena", 28)
	_label(_view, "Escolha quando os blocos devem ser executados no jogo.", 18, MUTED, true)
	for event_key in EVENT_NAMES:
		var event_title: String = EVENT_NAMES[event_key]
		var caption := "Quando você começa a jogar" if event_key == "start" else "Quando o jogador alcança a chegada"
		var count: int = _blocks(event_key).size()
		var card := _card(_view, SOFT)
		_button(card, event_title + "   ›", "Event_" + event_key, _open_event.bind(event_key), WHITE, ACCENT, 54)
		_label(card, "%s  ·  %s" % [caption, _count_text(count)], 16, MUTED, true)
	if _back_to_scene.is_valid():
		_button(_view, "‹  Voltar à cena", "BackToScene", _back_to_scene)


func _draw_event_editor() -> void:
	var header := HBoxContainer.new()
	header.add_theme_constant_override("separation", 12)
	_view.add_child(header)
	_button(header, "‹  Eventos", "BackToEvents", _open_event.bind(""))
	var title := _label(header, EVENT_NAMES[_event], 26)
	title.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	title.vertical_alignment = VERTICAL_ALIGNMENT_CENTER

	var blocks_to_draw := _blocks(_event)
	_label(_view, "Sequência  ·  %d/%d" % [blocks_to_draw.size(), MAX_BLOCKS], 20)
	_sequence_scroll = ScrollContainer.new()
	_sequence_scroll.name = "SequenceScroll"
	_sequence_scroll.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	_sequence_scroll.custom_minimum_size.y = 98
	_sequence_scroll.size_flags_vertical = Control.SIZE_EXPAND_FILL
	_view.add_child(_sequence_scroll)
	var rows := VBoxContainer.new()
	rows.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	rows.add_theme_constant_override("separation", 8)
	_sequence_scroll.add_child(rows)
	if blocks_to_draw.is_empty():
		_label(_card(rows, Color("#f3f1fa")), "Nenhum bloco neste evento.", 18, MUTED)
	for i in range(blocks_to_draw.size()):
		_draw_row(rows, i, blocks_to_draw[i], blocks_to_draw.size())

	_drop = DropZone.new()
	_drop.name = "DropTarget"
	_drop.source_id = _view.get_instance_id()
	_drop.allowed = _can_insert
	_drop.on_drop = _insert
	_drop.custom_minimum_size.y = 58
	_drop.add_theme_stylebox_override("panel", _style(WHITE, ACCENT, 2))
	_view.add_child(_drop)
	_drop_text = _label(_drop, "Solte um bloco aqui" if blocks_to_draw.size() < MAX_BLOCKS else "Limite de 12 blocos neste evento", 18, ACCENT)
	_drop_text.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	_drop_text.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
	_view.target = _drop

	_label(_view, "Paleta de blocos", 22)
	_label(_view, "Toque para adicionar ou arraste até a sequência.", 16, MUTED, true)
	for op in OPS:
		if op == "win" and _event == "goal":
			continue
		var spec: Array = OPS[op]
		var button := _button(_view, "≡   %s  ·  %s     +" % [spec[0], spec[1]], "Block_" + op, _insert.bind(op), spec[2], spec[3], 48)
		button.alignment = HORIZONTAL_ALIGNMENT_LEFT
		button.disabled = not _can_insert(op)
		button.set_drag_forwarding(_drag_data.bind(op, button), Callable(), Callable())
		_view.sources[op] = button


func _draw_row(parent: VBoxContainer, index: int, block: Dictionary, count: int) -> void:
	var op := str(block.get("op", ""))
	if not OPS.has(op):
		return
	var spec: Array = OPS[op]
	var card := _card(parent, spec[2])
	var bar := HBoxContainer.new()
	bar.add_theme_constant_override("separation", 5)
	card.add_child(bar)
	var text := _label(bar, "%d  %s" % [index + 1, spec[1]], 17, spec[3])
	text.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	text.text_overrun_behavior = TextServer.OVERRUN_TRIM_ELLIPSIS
	var up := _button(bar, "↑", "Up_%d" % index, _reorder.bind(index, -1), WHITE, spec[3], 44)
	up.tooltip_text = "Mover para cima"
	up.custom_minimum_size.x = 46
	up.disabled = index == 0
	var down := _button(bar, "↓", "Down_%d" % index, _reorder.bind(index, 1), WHITE, spec[3], 44)
	down.tooltip_text = "Mover para baixo"
	down.custom_minimum_size.x = 46
	down.disabled = index >= count - 1
	var remove := _button(bar, "×", "Remove_%d" % index, _remove.bind(index), WHITE, Color("#9b304b"), 44)
	remove.tooltip_text = "Remover bloco"
	remove.custom_minimum_size.x = 46
	match op:
		"move":
			var option := OptionButton.new()
			option.name = "Direction_%d" % index
			option.custom_minimum_size.y = 44
			_color_button(option, WHITE, spec[3])
			for direction in DIRECTION_LABELS:
				option.add_item(direction)
			option.select(maxi(0, DIRECTIONS.find(block.get("arg", "north"))))
			var popup := option.get_popup()
			popup.add_theme_stylebox_override("panel", _style(WHITE, BORDER))
			popup.add_theme_stylebox_override("hover", _style(SOFT, SOFT))
			popup.add_theme_color_override("font_color", INK)
			popup.add_theme_color_override("font_hover_color", INK)
			popup.add_theme_font_size_override("font_size", 18)
			popup.add_theme_constant_override("v_separation", 14)
			card.add_child(option)
			option.item_selected.connect(_set_direction.bind(index, option))
		"message":
			var field := LineEdit.new()
			field.name = "Message_%d" % index
			field.custom_minimum_size.y = 44
			field.placeholder_text = "Mensagem do jogo"
			field.max_length = 80
			field.text = str(block.get("arg", ""))
			field.add_theme_stylebox_override("normal", _style(WHITE, BORDER))
			field.add_theme_stylebox_override("focus", _style(WHITE, ACCENT, 2))
			field.add_theme_color_override("font_color", INK)
			field.add_theme_color_override("font_placeholder_color", MUTED)
			field.add_theme_color_override("caret_color", ACCENT)
			field.add_theme_font_size_override("font_size", 18)
			card.add_child(field)
			field.text_changed.connect(_set_message.bind(index, field))
			field.text_submitted.connect(func(_value: String): field.release_focus())


func _open_event(key: String) -> void:
	_event = key
	if is_instance_valid(_sequence_scroll):
		_sequence_scroll.scroll_vertical = 0
	_draw()


func _blocks(key: String) -> Array:
	return _scripts.get(key, [])


func _count_text(count: int) -> String:
	return "1 bloco" if count == 1 else "%d blocos" % count


func _can_insert(op: String) -> bool:
	return not _event.is_empty() and OPS.has(op) and (op != "win" or _event == "start") and _blocks(_event).size() < MAX_BLOCKS


func _insert(op: String) -> void:
	if not _can_insert(op):
		return
	var new_block := {"op": op}
	if op == "move":
		new_block["arg"] = "north"
	elif op == "message":
		new_block["arg"] = "Vamos jogar!"
	var next := _blocks(_event).duplicate(true)
	next.append(new_block)
	if _commit(next):
		_draw(true)


func _reorder(index: int, offset: int) -> void:
	var next := _blocks(_event).duplicate(true)
	var destination := index + offset
	if index < 0 or index >= next.size() or destination < 0 or destination >= next.size() or offset == 0:
		return
	var block: Dictionary = next.pop_at(index)
	next.insert(destination, block)
	if _commit(next):
		_draw()


func _remove(index: int) -> void:
	var next := _blocks(_event).duplicate(true)
	if index < 0 or index >= next.size():
		return
	next.remove_at(index)
	if _commit(next):
		_draw()


func _set_direction(choice: int, index: int, option: OptionButton) -> void:
	if choice < 0 or choice >= DIRECTIONS.size():
		return
	if not _set_arg(index, DIRECTIONS[choice]):
		option.select(maxi(0, DIRECTIONS.find(_blocks(_event)[index].get("arg", "north"))))


func _set_message(value: String, index: int, field: LineEdit) -> void:
	if not _set_arg(index, value.left(80)):
		var old_caret := field.caret_column
		field.text = str(_blocks(_event)[index].get("arg", ""))
		field.caret_column = mini(old_caret, field.text.length())


func _set_arg(index: int, argument: String) -> bool:
	var next := _blocks(_event).duplicate(true)
	if index < 0 or index >= next.size():
		return false
	if next[index].get("arg", "") == argument:
		return true
	next[index]["arg"] = argument
	return _commit(next)


func _commit(next: Array) -> bool:
	if not _changed.is_valid() or next == _blocks(_event):
		return false
	var candidate := _scripts.duplicate(true)
	if next.is_empty():
		candidate.erase(_event)
	else:
		candidate[_event] = next
	var result: Variant = _changed.call(candidate.duplicate(true))
	if result is bool and not result:
		return false
	_scripts = candidate
	return true


func _drag_data(_position: Vector2, op: String, source: Button) -> Variant:
	if not _can_insert(op):
		return null
	var spec: Array = OPS[op]
	var chip := Button.new()
	chip.text = "≡  " + str(spec[1])
	chip.custom_minimum_size = Vector2(184, 48)
	_color_button(chip, spec[2], spec[3])
	source.set_drag_preview(chip)
	return {"op": op, "source": _view.get_instance_id()}


func _highlight_drop(active: bool) -> void:
	if is_instance_valid(_drop):
		_drop.add_theme_stylebox_override("panel", _style(SOFT if active else WHITE, ACCENT, 3 if active else 2))
		_drop_text.text = "Solte aqui para adicionar" if active else "Solte um bloco aqui"


func _style(fill: Color, outline: Color, width := 1) -> StyleBoxFlat:
	var style := StyleBoxFlat.new()
	style.bg_color = fill
	style.border_color = outline
	style.set_border_width_all(width)
	style.set_corner_radius_all(10)
	style.content_margin_left = 10
	style.content_margin_right = 10
	style.content_margin_top = 5
	style.content_margin_bottom = 5
	return style


func _card(parent: Node, fill: Color) -> VBoxContainer:
	var panel := PanelContainer.new()
	panel.add_theme_stylebox_override("panel", _style(fill, fill.darkened(0.08)))
	parent.add_child(panel)
	var column := VBoxContainer.new()
	column.add_theme_constant_override("separation", 5)
	panel.add_child(column)
	return column


func _label(parent: Node, title: String, text_size: int, color := INK, wrap := false) -> Label:
	var label := Label.new()
	label.text = title
	label.add_theme_font_size_override("font_size", text_size)
	label.add_theme_color_override("font_color", color)
	label.mouse_filter = Control.MOUSE_FILTER_IGNORE
	if wrap:
		label.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	parent.add_child(label)
	return label


func _button(parent: Node, caption: String, node_name: String, action: Callable, fill := SOFT, color := ACCENT, height := 44) -> Button:
	var button := Button.new()
	button.name = node_name
	button.text = caption
	button.custom_minimum_size.y = height
	_color_button(button, fill, color)
	button.pressed.connect(action)
	parent.add_child(button)
	return button


func _color_button(button: Button, fill: Color, color: Color) -> void:
	for state in ["normal", "hover", "pressed", "disabled"]:
		var state_fill := fill
		if state == "hover":
			state_fill = fill.lightened(0.35)
		elif state == "pressed":
			state_fill = fill.darkened(0.09)
		elif state == "disabled":
			state_fill = Color("#e9e8ee")
		button.add_theme_stylebox_override(state, _style(state_fill, state_fill.darkened(0.13)))
	button.add_theme_stylebox_override("focus", _style(Color.TRANSPARENT, ACCENT, 2))
	for theme_color in ["font_color", "font_hover_color", "font_pressed_color", "font_focus_color"]:
		button.add_theme_color_override(theme_color, color)
	button.add_theme_color_override("font_disabled_color", Color("#77768a"))
	button.add_theme_font_size_override("font_size", 18)
