extends RefCounted

const PURPLE := Color("#6244bd")
const ON_PURPLE := Color("#ffffff")
const INK := Color("#25213a")
const MUTED := Color("#554e6a")
const BORDER := Color("#ded8ec")
const SURFACE := Color("#fbf9ff")
const TINT := Color("#ede6ff")
const WHITE := Color("#ffffff")

var palette: PanelContainer
var handles: Dictionary = {}
var inspector: PanelContainer
var inspector_caption: Label
var inspector_coordinates: Label
var inspector_remove: Button
var state: Label
var mode: Label
var controls: HBoxContainer
var event_page: VBoxContainer
var objects_page: VBoxContainer
var tabs: HBoxContainer

var _actions: Dictionary
var _header: PanelContainer
var _events: PanelContainer
var _objects: PanelContainer
var _save: Button
var _preview: Button
var _tab_buttons: Dictionary
var _selected_tab := "design"
var _is_preview := false


func build(overlay: CanvasLayer, catalog: Array, actions: Dictionary) -> void:
	_actions = actions
	_build_header(overlay)
	_build_palette(overlay, catalog)
	_events = _panel(overlay, Rect2(0, 96, 540, 739), SURFACE)
	event_page = _scroll(_inset(_events, 20, 16))
	_objects = _panel(overlay, Rect2(0, 96, 540, 739), SURFACE)
	objects_page = _scroll(_inset(_objects, 20, 16))
	_build_inspector(overlay)
	_build_footer(overlay)
	_sync()


func set_tab(tab: String) -> void:
	if not _tab_buttons.has(tab):
		return
	_selected_tab = tab
	_sync()


func set_preview(value: bool) -> void:
	_is_preview = value
	_sync()


func _sync() -> void:
	_header.visible = not _is_preview
	palette.visible = not _is_preview and _selected_tab == "design"
	_events.visible = not _is_preview and _selected_tab == "events"
	_objects.visible = not _is_preview and _selected_tab == "objects"
	if not palette.visible:
		inspector.hide()
	_save.visible = not _is_preview
	_preview.text = "Voltar à edição" if _is_preview else "Prévia"
	for key: String in _tab_buttons:
		var tab: Button = _tab_buttons[key]
		tab.set_pressed_no_signal(key == _selected_tab)


func _invoke(action: String) -> void:
	var callback: Callable = _actions.get(action, Callable())
	if callback.is_valid():
		callback.call()


func _change_tab(tab: String) -> void:
	set_tab(tab)
	var callback: Callable = _actions.get("tab_changed", Callable())
	if callback.is_valid():
		callback.call(tab)


func _build_header(overlay: CanvasLayer) -> void:
	_header = _panel(overlay, Rect2(0, 0, 540, 96), WHITE)
	var rows := _column(_inset(_header, 10, 4), 0)
	var brand := HBoxContainer.new()
	brand.custom_minimum_size.y = 48
	brand.add_theme_constant_override("separation", 10)
	rows.add_child(brand)
	var emblem := Label.new()
	emblem.text = "3D"
	emblem.custom_minimum_size = Vector2(34, 30)
	emblem.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	emblem.size_flags_vertical = Control.SIZE_SHRINK_CENTER
	emblem.add_theme_stylebox_override("normal", _style(TINT, Color.TRANSPARENT, 7))
	emblem.add_theme_color_override("font_color", PURPLE)
	emblem.add_theme_font_size_override("font_size", 15)
	brand.add_child(emblem)
	var title := _label(brand, "Sketchware 3D", 23)
	title.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	mode = _label(brand, "EDIÇÃO", 13, PURPLE)
	mode.horizontal_alignment = HORIZONTAL_ALIGNMENT_RIGHT

	tabs = HBoxContainer.new()
	tabs.add_theme_constant_override("separation", 6)
	rows.add_child(tabs)
	for entry in [["design", "Design"], ["events", "Eventos"], ["objects", "Objetos"]]:
		var tab := _button(tabs, entry[1], 16, false, 35)
		tab.toggle_mode = true
		tab.size_flags_horizontal = Control.SIZE_EXPAND_FILL
		tab.pressed.connect(_change_tab.bind(entry[0]))
		_tab_buttons[entry[0]] = tab


func _build_palette(overlay: CanvasLayer, catalog: Array) -> void:
	palette = _panel(overlay, Rect2(0, 96, 120, 739), SURFACE)
	var rows := _column(_inset(palette, 6, 6), 4)
	_label(rows, "PALETAS", 13, PURPLE)
	_label(rows, "Toque ou arraste", 11, MUTED)
	var separator := HSeparator.new()
	separator.mouse_filter = Control.MOUSE_FILTER_IGNORE
	rows.add_child(separator)
	var stack := _scroll(rows, true)
	var category := ""
	for entry: Dictionary in catalog:
		var next_category: String = entry.get("category", "")
		if next_category != category:
			category = next_category
			var category_label := _label(stack, category, 12, PURPLE)
			category_label.custom_minimum_size.y = 22
			category_label.clip_text = true
		var button := _button(stack, entry.get("label", ""), 14, false, 38)
		button.clip_text = true
		button.tooltip_text = entry.get("hint", "")
		handles[entry["id"]] = button


func _build_inspector(overlay: CanvasLayer) -> void:
	inspector = _panel(overlay, Rect2(132, 638, 392, 196), WHITE, 9)
	var rows := _column(_inset(inspector, 11, 8), 6)
	var heading := HBoxContainer.new()
	rows.add_child(heading)
	var title := _label(heading, "Propriedades", 17, PURPLE)
	title.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	var close := _button(heading, "Fechar", 13, false, 33)
	close.pressed.connect(_invoke.bind("close_inspector"))
	var stack := _scroll(rows)
	inspector_caption = _label(stack, "", 18)
	inspector_caption.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	inspector_coordinates = _label(stack, "", 15, MUTED)
	inspector_coordinates.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	inspector_remove = _button(stack, "Remover", 15, false, 38)
	inspector_remove.pressed.connect(_invoke.bind("remove"))
	inspector.hide()


func _build_footer(overlay: CanvasLayer) -> void:
	var footer := _panel(overlay, Rect2(0, 835, 540, 125), WHITE)
	var rows := _column(_inset(footer, 12, 6), 6)
	state = _label(rows, "", 16, MUTED)
	state.custom_minimum_size.y = 43
	state.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	state.max_lines_visible = 2
	controls = HBoxContainer.new()
	controls.alignment = BoxContainer.ALIGNMENT_END
	controls.add_theme_constant_override("separation", 8)
	rows.add_child(controls)
	_save = _button(controls, "Salvar", 16, false, 46)
	_save.custom_minimum_size.x = 89
	_save.pressed.connect(_invoke.bind("save"))
	_preview = _button(controls, "Prévia", 16, true, 46)
	_preview.custom_minimum_size.x = 102
	_preview.pressed.connect(_invoke.bind("preview"))


func _style(fill: Color, border: Color, corner: int = 0) -> StyleBoxFlat:
	var style := StyleBoxFlat.new()
	style.bg_color = fill
	style.border_color = border
	if border.a > 0:
		style.set_border_width_all(1)
	style.set_corner_radius_all(corner)
	return style


func _panel(parent: Node, bounds: Rect2, fill: Color, corner: int = 0) -> PanelContainer:
	var panel := PanelContainer.new()
	panel.add_theme_stylebox_override("panel", _style(fill, BORDER, corner))
	parent.add_child(panel)
	panel.position = bounds.position
	panel.size = bounds.size
	return panel


func _inset(parent: Node, horizontal: int, vertical: int) -> MarginContainer:
	var inset := MarginContainer.new()
	inset.add_theme_constant_override("margin_left", horizontal)
	inset.add_theme_constant_override("margin_right", horizontal)
	inset.add_theme_constant_override("margin_top", vertical)
	inset.add_theme_constant_override("margin_bottom", vertical)
	parent.add_child(inset)
	return inset


func _column(parent: Node, separation: int) -> VBoxContainer:
	var stack := VBoxContainer.new()
	stack.add_theme_constant_override("separation", separation)
	parent.add_child(stack)
	return stack


func _scroll(parent: Node, compact: bool = false) -> VBoxContainer:
	var scroller := ScrollContainer.new()
	scroller.horizontal_scroll_mode = ScrollContainer.SCROLL_MODE_DISABLED
	scroller.size_flags_vertical = Control.SIZE_EXPAND_FILL
	var scrollbar := scroller.get_v_scroll_bar()
	scrollbar.custom_minimum_size.x = 6 if compact else 9
	for name in ["grabber", "grabber_highlight", "grabber_pressed"]:
		var track := _style(Color("#b3a4d5"), Color.TRANSPARENT, 4)
		track.content_margin_left = 3
		track.content_margin_right = 3
		scrollbar.add_theme_stylebox_override(name, track)
	parent.add_child(scroller)
	var stack := _column(scroller, 5)
	stack.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	return stack


func _label(parent: Node, value: String, font_size: int, color: Color = INK) -> Label:
	var label := Label.new()
	label.text = value
	label.add_theme_color_override("font_color", color)
	label.add_theme_font_size_override("font_size", font_size)
	parent.add_child(label)
	return label


func _button(parent: Node, value: String, font_size: int, filled: bool, height: int) -> Button:
	var button := Button.new()
	button.text = value
	button.custom_minimum_size.y = height
	button.add_theme_font_size_override("font_size", font_size)
	var normal_fill := PURPLE if filled else WHITE
	var hover_fill := Color("#5135a7") if filled else TINT
	button.add_theme_stylebox_override("normal", _style(normal_fill, PURPLE if filled else BORDER, 7))
	button.add_theme_stylebox_override("hover", _style(hover_fill, PURPLE, 7))
	button.add_theme_stylebox_override("pressed", _style(hover_fill if filled else TINT, PURPLE, 7))
	button.add_theme_stylebox_override("focus", _style(Color.TRANSPARENT, PURPLE, 7))
	var color := ON_PURPLE if filled else INK
	for name in ["font_color", "font_hover_color", "font_pressed_color", "font_focus_color", "font_hover_pressed_color"]:
		button.add_theme_color_override(name, color)
	parent.add_child(button)
	return button
