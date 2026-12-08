extends Node3D

const SceneModel = preload("res://game3d/scene_model.gd")
const EditorShell = preload("res://game3d/editor_shell.gd")
const EditorLogic = preload("res://game3d/editor_logic.gd")
const OBJECT_CATALOG := [
	{"category": "Mundo 3D", "id": "cube", "label": "Cubo", "hint": "Arraste um cubo para o palco."},
	{"category": "Mundo 3D", "id": "sphere", "label": "Esfera", "hint": "Arraste uma esfera para o palco."},
	{"category": "Mundo 3D", "id": "cylinder", "label": "Cilindro", "hint": "Arraste um cilindro para o palco."},
	{"category": "Jogabilidade", "id": "platform", "label": "Plataforma", "hint": "Uma base baixa que ocupa uma célula."},
	{"category": "Jogabilidade", "id": "goal", "label": "Chegada", "hint": "Marca onde o jogador vence."}
]
const DIRECTIONS := {
	"north": Vector3i(0, 0, -1), "east": Vector3i(1, 0, 0),
	"south": Vector3i(0, 0, 1), "west": Vector3i(-1, 0, 0)
}
const DEFAULT_SAVE_PATH := "user://sketchware_3d_scene.json"
const BUNDLED_SCENE_PATH := "res://scene3d.json"
@export var standalone := false
var save_path := DEFAULT_SAVE_PATH
const NO_POINTER := -2
const MOUSE_POINTER := -1
const DRAG_DISTANCE := 12.0
const EDITOR_GRID_LIMIT := 5
const CAMERA_OFFSET := Vector3(6.39822, 8.0, 6.32951)
const CAMERA_EASE := 8.0
const CUBE_COLORS := [Color("#917aff"), Color("#46dcd1"), Color("#f2a65c")]
const CELLS := [Vector3i(0, 0, 0), Vector3i(-2, 0, 0), Vector3i(1, 0, -2), Vector3i(2, 0, 1), Vector3i(-1, 0, 2), Vector3i(1, 0, 2)]
var model = SceneModel.new()
var objects: Node3D
var camera: Camera3D
var state: Label
var mode: Label
var movement: HBoxContainer
var restart: Button
var player: MeshInstance3D
var player_cell := Vector3i(0, 0, 3)
var selected_cell: Variant = null
var marker: MeshInstance3D
var ghost: MeshInstance3D
var ghost_material: StandardMaterial3D
var palette: PanelContainer
var palette_handle: Button
var goal_handle: Button
var inspector: PanelContainer
var inspector_coordinates: Label
var inspector_caption: Label
var inspector_remove: Button
var active_pointer := NO_POINTER
var pointer_start := Vector2.ZERO
var drag_origin: Variant = null
var drag_target: Variant = null
var dragging := false
var from_palette := false
var goal_drag := false
var won := false
var camera_focus := Vector3.ZERO
var preview := false
var scene_read_error := false
var shell = EditorShell.new()
var logic = EditorLogic.new()
var current_tab := "design"
var drag_tool := ""
var palette_scrolling := false
var last_pointer := Vector2.ZERO

func _ready() -> void:
	if standalone:
		_build_world()
		_build_play_interface()
		if not model.load_scene(BUNDLED_SCENE_PATH):
			scene_read_error = true
			_set_state("Não foi possível abrir a cena do jogo." if FileAccess.file_exists(BUNDLED_SCENE_PATH) else "O arquivo da cena não está no pacote.")
			_update_camera()
			return
		_redraw()
		_restart_play()
		return
	for arg: String in OS.get_cmdline_user_args():
		if arg.begins_with("scene_file="):
			save_path = arg.trim_prefix("scene_file=")
	_build_world()
	_build_interface()
	var existing_scene := FileAccess.file_exists(save_path)
	if not model.load_scene(save_path):
		scene_read_error = existing_scene
		model.add_cube(CELLS[0])
		model.add_cube(CELLS[1])
		model.add_cube(CELLS[2])
	_redraw()
	_update_camera()
	_set_state("Cena não pôde ser lida. Arquivo preservado." if scene_read_error else "Cena carregada.")

func _process(delta: float) -> void:
	if preview:
		camera_focus = camera_focus.lerp(_preview_focus(), 1.0 - exp(-CAMERA_EASE * delta))
		_update_camera()

func _material(color: Color) -> StandardMaterial3D:
	var material := StandardMaterial3D.new()
	material.albedo_color = color
	material.roughness = 0.72
	return material

func _box(parent: Node3D, size: Vector3, pos: Vector3, color: Color) -> void:
	var mesh := BoxMesh.new()
	mesh.size = size
	var instance := MeshInstance3D.new()
	instance.mesh = mesh
	instance.material_override = _material(color)
	parent.add_child(instance)
	instance.position = pos

func _build_world() -> void:
	var environment := WorldEnvironment.new()
	var settings := Environment.new()
	settings.background_mode = Environment.BG_COLOR
	settings.background_color = Color("#111529")
	settings.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	settings.ambient_light_color = Color("#c1caff")
	settings.ambient_light_energy = 0.59
	environment.environment = settings
	add_child(environment)
	var sun := DirectionalLight3D.new()
	sun.rotation_degrees = Vector3(-55, -28, 0)
	sun.light_color = Color("#fff0dd")
	sun.light_energy = 1.4
	sun.shadow_enabled = true
	add_child(sun)
	_box(self, Vector3(12, 0.18, 12), Vector3(0, -0.11, 0), Color("#252b48"))
	for i in range(-5, 6):
		_box(self, Vector3(0.022, 0.01, 12), Vector3(i, -0.014, 0), Color("#485372"))
		_box(self, Vector3(12, 0.01, 0.022), Vector3(0, -0.014, i), Color("#485372"))
	marker = MeshInstance3D.new()
	var marker_mesh := BoxMesh.new()
	marker_mesh.size = Vector3(0.84, 0.035, 0.84)
	marker.mesh = marker_mesh
	marker.material_override = _material(Color("#758dff"))
	marker.visible = false
	add_child(marker)
	ghost = MeshInstance3D.new()
	var ghost_mesh := BoxMesh.new()
	ghost_mesh.size = Vector3(0.99, 0.95, 0.99)
	ghost.mesh = ghost_mesh
	ghost_material = _material(Color(0.48, 0.93, 0.79, 0.58))
	ghost_material.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	ghost.material_override = ghost_material
	ghost.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	ghost.hide()
	add_child(ghost)
	objects = Node3D.new()
	add_child(objects)
	player = MeshInstance3D.new()
	var avatar := SphereMesh.new()
	avatar.radius = 0.38
	avatar.height = 0.76
	player.mesh = avatar
	player.material_override = _material(Color("#ffda85"))
	player.visible = false
	add_child(player)
	camera = Camera3D.new()
	camera.projection = Camera3D.PROJECTION_ORTHOGONAL
	camera.size = 11.0
	camera.current = true
	add_child(camera)

func _build_interface() -> void:
	var overlay := CanvasLayer.new()
	add_child(overlay)
	shell.build(overlay, OBJECT_CATALOG, {
		"tab_changed": _open_tab,
		"save": _save,
		"preview": _toggle_preview,
		"remove": _remove_selected,
		"close_inspector": func(): inspector.hide()
	})
	palette = shell.palette
	palette_handle = shell.handles["cube"]
	goal_handle = shell.handles["goal"]
	inspector = shell.inspector
	inspector_caption = shell.inspector_caption
	inspector_coordinates = shell.inspector_coordinates
	inspector_remove = shell.inspector_remove
	var inspector_cards: Node = inspector_remove.get_parent()
	_panel_button(inspector_cards, "Ver eventos da cena").pressed.connect(_open_tab.bind("events"))
	_panel_button(inspector_cards, "Ver lista de objetos").pressed.connect(_open_tab.bind("objects"))
	state = shell.state
	mode = shell.mode
	movement = HBoxContainer.new()
	movement.add_theme_constant_override("separation", 6)
	movement.position = Vector2(26, 765)
	overlay.add_child(movement)
	_move_button("Norte", Vector3i(0, 0, -1))
	_move_button("Sul", Vector3i(0, 0, 1))
	_move_button("Oeste", Vector3i(-1, 0, 0))
	_move_button("Leste", Vector3i(1, 0, 0))
	movement.hide()

func _open_tab(tab: String) -> void:
	_cancel_gesture()
	current_tab = tab
	shell.set_tab(tab)
	marker.visible = tab == "design" and selected_cell != null
	if tab == "objects":
		_populate_objects()
	elif tab == "events":
		logic.render(shell.event_page, model.scripts, _save_scripts)

func _populate_objects() -> void:
	for child in shell.objects_page.get_children():
		shell.objects_page.remove_child(child)
		child.queue_free()
	_panel_label(shell.objects_page, "Objetos desta cena", 24, Color("#25213a"))
	var entries: VBoxContainer = shell.objects_page
	var cells: Array[Vector3i] = model.cubes.duplicate()
	if model.goal != null:
		cells.append(model.goal)
	if cells.is_empty():
		_panel_label(entries, "Adicione objetos na aba Design.", 20, Color("#4a465a"))
	for cell in cells:
		var button := _panel_button(entries, "%s   X %d · Y %d · Z %d" % [_object_name(cell), cell.x, cell.y, cell.z])
		button.alignment = HORIZONTAL_ALIGNMENT_LEFT
		button.pressed.connect(_edit_list_object.bind(cell))

func _edit_list_object(cell: Vector3i) -> void:
	_open_tab("design")
	_select_cell(cell)

func _save_scripts(next: Dictionary) -> bool:
	if not _can_edit():
		return false
	var before: Dictionary = model.scripts.duplicate(true)
	if not model.set_scripts(next):
		return false
	if not model.save(save_path):
		model.set_scripts(before)
		_set_state("Falha ao salvar os blocos. Nada foi alterado.")
		return false
	_set_state("Blocos salvos.")
	return true

func _run_event(key: String) -> void:
	for block: Dictionary in model.scripts.get(key, []):
		match block["op"]:
			"move":
				if not won:
					_try_move(DIRECTIONS[block["arg"]])
				elif key == "goal":
					# An arrival sequence may position the player after victory without retriggering the goal.
					var step: Vector3i = player_cell + DIRECTIONS[block["arg"]]
					if _walkable(step):
						_position_player(step)
			"message":
				_set_state(str(block["arg"]))
			"win":
				if not won:
					_finish_game()
		if key == "start" and won:
			break

func _finish_game(reached_goal := false) -> void:
	if won:
		return
	won = true
	movement.hide()
	if standalone:
		restart.show()
	_set_state("Vitória! Você chegou." if reached_goal else "Vitória!")
	if reached_goal:
		_run_event("goal")

func _build_play_interface() -> void:
	var overlay := CanvasLayer.new()
	add_child(overlay)
	var top := VBoxContainer.new()
	top.position = Vector2(26, 28)
	overlay.add_child(top)
	_panel_label(top, "JOGO 3D", 28, Color("#b5a8ff"))
	state = _panel_label(top, "", 21, Color("#cbd2ed"))
	state.custom_minimum_size.x = 488
	state.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	movement = HBoxContainer.new()
	movement.add_theme_constant_override("separation", 6)
	movement.position = Vector2(26, 827)
	overlay.add_child(movement)
	_move_button("Norte", Vector3i(0, 0, -1))
	_move_button("Sul", Vector3i(0, 0, 1))
	_move_button("Oeste", Vector3i(-1, 0, 0))
	_move_button("Leste", Vector3i(1, 0, 0))
	movement.hide()
	restart = Button.new()
	restart.text = "Jogar novamente"
	restart.position = Vector2(26, 827)
	restart.custom_minimum_size = Vector2(217, 57)
	restart.add_theme_font_size_override("font_size", 20)
	overlay.add_child(restart)
	restart.pressed.connect(_restart_play)
	restart.hide()

func _restart_play() -> void:
	if not standalone or scene_read_error:
		return
	preview = true
	won = false
	player_cell = _find_spawn()
	player.position = Vector3(player_cell) + Vector3(0, 0.38, 0)
	player.show()
	movement.show()
	restart.hide()
	camera_focus = _preview_focus()
	_update_camera()
	_set_state("Chegue ao ponto verde." if model.goal != null else "Explore a cena com os controles.")
	_run_event("start")

func _panel_label(parent: Node, title: String, font_size: int, color: Color) -> Label:
	var label := Label.new()
	label.text = title
	label.add_theme_font_size_override("font_size", font_size)
	label.add_theme_color_override("font_color", color)
	parent.add_child(label)
	return label

func _panel_button(parent: Node, label: String) -> Button:
	var button := Button.new()
	button.text = label
	button.custom_minimum_size.y = 44
	button.add_theme_font_size_override("font_size", 17)
	parent.add_child(button)
	return button

func _move_button(label: String, direction: Vector3i) -> void:
	var button := Button.new()
	button.text = label
	button.custom_minimum_size = Vector2(115, 57)
	button.add_theme_font_size_override("font_size", 20)
	movement.add_child(button)
	button.pressed.connect(func(): _try_move(direction))

func _try_move(direction: Vector3i) -> void:
	if not preview or won:
		return
	var next := player_cell + direction
	if not _walkable(next):
		_set_state("Caminho bloqueado.")
		return
	_position_player(next)
	if player_cell == model.goal:
		_finish_game(true)
	else:
		_set_state("Posição: %d, %d." % [player_cell.x, player_cell.z])

func _walkable(cell: Vector3i) -> bool:
	return absi(cell.x) <= 5 and absi(cell.z) <= 5 and cell not in model.cubes

func _position_player(cell: Vector3i) -> void:
	player_cell = cell
	player.position = Vector3(cell) + Vector3(0, 0.38, 0)

func _input(event: InputEvent) -> void:
	if standalone:
		if event is InputEventKey and event.pressed:
			var direction := Vector3i.ZERO
			match event.physical_keycode if event.physical_keycode != KEY_NONE else event.keycode:
				KEY_UP, KEY_W:
					direction = Vector3i(0, 0, -1)
				KEY_DOWN, KEY_S:
					direction = Vector3i(0, 0, 1)
				KEY_LEFT, KEY_A:
					direction = Vector3i(-1, 0, 0)
				KEY_RIGHT, KEY_D:
					direction = Vector3i(1, 0, 0)
			if direction != Vector3i.ZERO:
				_try_move(direction)
				get_viewport().set_input_as_handled()
		return
	if preview or current_tab != "design" or event.device == InputEvent.DEVICE_ID_EMULATION:
		return
	var pointer_id := NO_POINTER
	var pointer := Vector2.ZERO
	var pressed := false
	var moved := false
	var cancelled := false
	if event is InputEventScreenTouch:
		pointer_id = event.index
		pointer = event.position
		pressed = event.pressed
		cancelled = event.canceled
	elif event is InputEventScreenDrag:
		pointer_id = event.index
		pointer = event.position
		moved = true
	elif event is InputEventMouseMotion:
		pointer_id = MOUSE_POINTER
		pointer = event.position
		moved = true
	elif event is InputEventMouseButton and event.button_index == MOUSE_BUTTON_LEFT:
		pointer_id = MOUSE_POINTER
		pointer = event.position
		pressed = event.pressed
	else:
		return

	if active_pointer == NO_POINTER:
		if not pressed or cancelled:
			return
		var tool := _palette_tool_at(pointer)
		if tool.is_empty() and not _is_stage_point(pointer):
			return
		active_pointer = pointer_id
		pointer_start = pointer
		last_pointer = pointer
		drag_tool = tool
		from_palette = not tool.is_empty()
		drag_origin = null if from_palette else _pick_object(pointer)
		goal_drag = tool == "goal" or (drag_origin != null and drag_origin == model.goal)
	elif active_pointer != pointer_id or pressed:
		return
	elif cancelled:
		_cancel_gesture()
	elif moved:
		_update_gesture(pointer)
	else:
		_finish_gesture(pointer)
	get_viewport().set_input_as_handled()

func _is_stage_point(pointer: Vector2) -> bool:
	if current_tab != "design" or pointer.y < 96.0 or pointer.y >= 835.0:
		return false
	if palette.get_global_rect().has_point(pointer):
		return false
	return not inspector.visible or not inspector.get_global_rect().has_point(pointer)

func _palette_tool_at(pointer: Vector2) -> String:
	if not palette.visible or not palette.get_global_rect().has_point(pointer):
		return ""
	for id: String in shell.handles:
		var handle: Button = shell.handles[id]
		var scroll := handle.get_parent().get_parent() as ScrollContainer
		if handle.is_visible_in_tree() and scroll != null and scroll.get_global_rect().has_point(pointer) and handle.get_global_rect().has_point(pointer):
			return id
	return ""

func _grid_cell(pointer: Vector2) -> Variant:
	if not _is_stage_point(pointer):
		return null
	var hit: Variant = Plane(Vector3.UP, 0.0).intersects_ray(camera.project_ray_origin(pointer), camera.project_ray_normal(pointer))
	if hit == null:
		return null
	var position_3d: Vector3 = hit
	var cell := Vector3i(roundi(position_3d.x), 0, roundi(position_3d.z))
	return cell if absi(cell.x) <= EDITOR_GRID_LIMIT and absi(cell.z) <= EDITOR_GRID_LIMIT else null

func _pick_object(pointer: Vector2) -> Variant:
	var origin := camera.project_ray_origin(pointer)
	var direction := camera.project_ray_normal(pointer)
	var best_distance := INF
	var closest: Variant = null
	var occupied: Array[Vector3i] = model.cubes.duplicate()
	if model.goal != null:
		occupied.append(model.goal)
	for cell: Vector3i in occupied:
		var width := 0.46 if cell == model.goal else 0.91
		var height := 0.24 if cell != model.goal and model.shape_at(cell) == "platform" else 0.91
		var bounds := AABB(Vector3(cell) - Vector3(width / 2.0, 0, width / 2.0), Vector3(width, height, width))
		var hit: Variant = bounds.intersects_ray(origin, direction)
		if hit != null:
			var point: Vector3 = hit
			var distance := origin.distance_squared_to(point)
			if distance < best_distance:
				best_distance = distance
				closest = cell
	return closest

func _update_gesture(pointer: Vector2) -> void:
	if not from_palette and drag_origin == null:
		return
	if not dragging and pointer_start.distance_to(pointer) < DRAG_DISTANCE and not palette_scrolling:
		return
	var total := pointer - pointer_start
	if not dragging and from_palette and (palette_scrolling or
			(palette.get_global_rect().has_point(pointer) and absf(total.y) > absf(total.x) * 1.25)):
		palette_scrolling = true
		var handle: Button = shell.handles[drag_tool]
		var scroll := handle.get_parent().get_parent() as ScrollContainer
		if scroll != null:
			scroll.scroll_vertical -= roundi(pointer.y - last_pointer.y)
		last_pointer = pointer
		return
	dragging = true
	inspector.hide()
	drag_target = _grid_cell(pointer)
	ghost.visible = drag_target != null
	if drag_target != null:
		ghost.position = Vector3(drag_target) + Vector3(0, 0.455, 0)
		ghost_material.albedo_color = Color(0.48, 0.93, 0.79, 0.58) if _can_drop(drag_target) else Color(0.98, 0.39, 0.43, 0.66)

func _finish_gesture(pointer: Vector2) -> void:
	if palette_scrolling:
		_cancel_gesture()
		return
	if dragging:
		var cell: Variant = _grid_cell(pointer)
		if cell != null and _can_drop(cell) and _can_edit():
			if goal_drag:
				_place_goal(cell)
			elif from_palette:
				_add_at(cell, drag_tool)
			elif cell != drag_origin:
				_move_cube_to(drag_origin, cell)
			else:
				_select_cell(cell)
		elif cell != null:
			_set_state("Célula ocupada ou indisponível.")
	elif from_palette:
		if _palette_tool_at(pointer) == drag_tool:
			if goal_drag:
				_place_selected_goal()
			else:
				_add_shape(drag_tool)
	else:
		var cell: Variant = _pick_object(pointer) if _is_stage_point(pointer) else null
		_select_cell(cell if cell != null else _grid_cell(pointer))
	_cancel_gesture()

func _can_drop(cell: Vector3i) -> bool:
	if scene_read_error or preview:
		return false
	if goal_drag:
		return cell not in model.cubes
	if cell == model.goal:
		return false
	if from_palette:
		return cell not in model.cubes and model.cubes.size() < SceneModel.MAX_OBJECTS
	return cell == drag_origin or cell not in model.cubes

func _cancel_gesture() -> void:
	active_pointer = NO_POINTER
	dragging = false
	from_palette = false
	drag_tool = ""
	palette_scrolling = false
	goal_drag = false
	drag_origin = null
	drag_target = null
	ghost.hide()

func _notification(what: int) -> void:
	if ghost != null and what == NOTIFICATION_APPLICATION_FOCUS_OUT:
		_cancel_gesture()

func _select_cell(cell: Variant) -> void:
	selected_cell = cell
	marker.visible = cell != null
	if cell != null:
		marker.position = Vector3(cell)
		_set_state("Célula selecionada: %d, %d." % [cell.x, cell.z])
	inspector.visible = current_tab == "design" and cell != null and (cell in model.cubes or cell == model.goal) and not preview
	if inspector.visible:
		inspector_caption.text = _object_name(cell) + " • Propriedades"
		inspector_remove.text = "Remover objeto"
		inspector_coordinates.text = "Posição · X %d    Y %d    Z %d" % [cell.x, cell.y, cell.z]

func _move_cube_to(origin: Vector3i, target: Vector3i) -> void:
	if standalone or not model.move_cube(origin, target):
		return
	if not model.save(save_path):
		model.move_cube(target, origin)
		_select_cell(origin)
		_set_state("Falha ao salvar. Nada foi alterado.")
		return
	_redraw()
	_select_cell(target)
	_set_state("Objeto movido e cena salva.")

func _object_name(cell: Vector3i) -> String:
	var id: String = "goal" if cell == model.goal else model.shape_at(cell)
	for row: Dictionary in OBJECT_CATALOG:
		if row["id"] == id:
			return row["label"]
	return "Objeto"

func _can_edit() -> bool:
	if standalone:
		return false
	if scene_read_error:
		_set_state("Arquivo original preservado.")
		return false
	if preview:
		_set_state("Volte à edição para alterar objetos.")
		return false
	return true

func _add_cube() -> void:
	_add_shape("cube")

func _add_shape(shape: String) -> void:
	if not _can_edit():
		return
	if selected_cell != null and selected_cell not in model.cubes and selected_cell != model.goal:
		_add_at(selected_cell, shape)
		return
	for cell: Vector3i in CELLS:
		if cell not in model.cubes and cell != model.goal:
			_add_at(cell, shape)
			return
	_set_state("Toque em uma célula livre da grade.")

func _add_at(cell: Vector3i, shape := "cube") -> void:
	if standalone:
		return
	if not model.add_cube(cell, shape):
		_set_state("Célula ocupada ou limite atingido.")
		return
	if not model.save(save_path):
		model.remove_cube(cell)
		_set_state("Falha ao salvar. Nada foi alterado.")
		return
	_redraw()
	_select_cell(cell)
	_set_state(_object_name(cell) + " · adicionado e salvo.")

func _place_selected_goal() -> void:
	if selected_cell == null:
		_set_state("Escolha uma célula livre.")
	else:
		_place_goal(selected_cell)

func _place_goal(cell: Vector3i) -> void:
	if standalone:
		return
	if not _can_edit():
		return
	var before: Variant = model.goal
	if not model.set_goal(cell):
		_set_state("Célula ocupada ou indisponível.")
		return
	if not model.save(save_path):
		model.goal = before
		_set_state("Falha ao salvar. Nada foi alterado.")
		return
	_redraw()
	_select_cell(cell)
	_set_state("Chegada salva.")

func _remove_selected() -> void:
	if selected_cell == null or selected_cell != model.goal:
		_remove_cube()
		return
	if not _can_edit():
		return
	var before: Variant = model.goal
	model.goal = null
	if not model.save(save_path):
		model.goal = before
		_set_state("Falha ao salvar. Nada foi alterado.")
		return
	_redraw()
	_select_cell(selected_cell)
	_set_state("Chegada removida.")

func _remove_cube() -> void:
	if not _can_edit():
		return
	if selected_cell == null:
		_set_state("Selecione a célula de um cubo primeiro.")
		return
	var cell: Vector3i = selected_cell
	var previous: Array[Vector3i] = model.cubes.duplicate()
	var shape: String = model.shape_at(cell)
	if not model.remove_cube(cell):
		_set_state("Não há um cubo nesta célula.")
		return
	if not model.save(save_path):
		model.add_cube(cell, shape)
		model.cubes = previous
		_set_state("Falha ao salvar. Nada foi alterado.")
		return
	_redraw()
	_select_cell(cell)
	_set_state("Objeto removido e cena salva.")

func _save() -> void:
	if standalone:
		return
	if scene_read_error:
		_set_state("Não salvei: o arquivo original está preservado.")
		return
	_set_state("Cena salva neste dispositivo." if model.save(save_path) else "Não foi possível salvar.")

func _find_spawn() -> Vector3i:
	var preferred := Vector3i(0, 0, 3)
	if preferred not in model.cubes and preferred != model.goal:
		return preferred
	for z in range(3, 6):
		for x in range(-5, 6):
			var cell := Vector3i(x, 0, z)
			if cell not in model.cubes and cell != model.goal:
				return cell
	for z in range(-5, 3):
		for x in range(-5, 6):
			var cell := Vector3i(x, 0, z)
			if cell not in model.cubes and cell != model.goal:
				return cell
	return preferred

func _toggle_preview() -> void:
	if standalone:
		return
	_cancel_gesture()
	preview = not preview
	won = false
	shell.set_preview(preview)
	inspector.hide()
	mode.text = "PRÉVIA 3D" if preview else "Cena inicial"
	movement.visible = preview
	player.visible = preview
	marker.visible = not preview and current_tab == "design" and selected_cell != null
	if preview:
		player_cell = _find_spawn()
		player.position = Vector3(player_cell) + Vector3(0, 0.38, 0)
	camera_focus = _preview_focus() if preview else Vector3.ZERO
	_update_camera()
	var playing_text := "Chegue ao ponto verde." if model.goal != null else "Teste o movimento pelos controles."
	_set_state(playing_text if preview else "Edição retomada.")
	if preview:
		_run_event("start")

func _set_state(message: String) -> void:
	if standalone:
		state.text = message
		return
	state.text = "%s  ·  %d objetos" % [message, (model.cubes.size() + (0 if model.goal == null else 1))]

func _redraw() -> void:
	for child in objects.get_children():
		objects.remove_child(child)
		child.queue_free()
	for i in model.cubes.size():
		var cell: Vector3i = model.cubes[i]
		var color: Color = CUBE_COLORS[i % CUBE_COLORS.size()]
		match model.shape_at(cell):
			"platform":
				_box(objects, Vector3(0.91, 0.24, 0.91), Vector3(cell) + Vector3.UP * 0.12, color)
			"sphere":
				var sphere := SphereMesh.new()
				sphere.radius = 0.45
				sphere.height = 0.90
				_add_mesh(sphere, cell, color)
			"cylinder":
				var cylinder := CylinderMesh.new()
				cylinder.top_radius = 0.43
				cylinder.bottom_radius = 0.43
				cylinder.height = 0.91
				_add_mesh(cylinder, cell, color)
			_:
				_box(objects, Vector3(0.91, 0.91, 0.91), Vector3(cell) + Vector3.UP * 0.455, color)

	if model.goal != null:
		var cell: Vector3 = Vector3(model.goal)
		_box(objects, Vector3(0.86, 0.10, 0.86), cell + Vector3.UP * 0.05, Color("#145142"))
		_box(objects, Vector3(0.10, 0.83, 0.10), cell + Vector3.UP * 0.43, Color("#d7fff2"))
		_box(objects, Vector3(0.43, 0.30, 0.13), cell + Vector3.UP * 0.70, Color("#4fed97"))

func _add_mesh(mesh: PrimitiveMesh, cell: Vector3i, color: Color) -> void:
	var instance := MeshInstance3D.new()
	instance.mesh = mesh
	instance.material_override = _material(color)
	objects.add_child(instance)
	instance.position = Vector3(cell) + Vector3.UP * 0.455

func _preview_focus() -> Vector3:
	var focus := Vector3(player_cell)
	if model.goal != null:
		var goal_position := Vector3(model.goal)
		var distance := focus.distance_to(goal_position)
		# Keep a nearby finish visible without pulling the camera away from the player.
		focus = focus.lerp(goal_position, 0.5 * (1.0 - smoothstep(2.0, 4.0, distance)))
	return focus

func _update_camera() -> void:
	camera.position = camera_focus + CAMERA_OFFSET
	camera.look_at(camera_focus + Vector3(0, 0.05, 0))
