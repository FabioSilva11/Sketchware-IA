extends Node3D
## Android embedding adapter. All editors, panels and menus are native Android views.
const View = preload("native_3d_viewport.tscn")
const Play = preload("scene_playtest.gd")
const BRIDGE := "Sketchware3DViewport"
var viewport: Node3D
var active_game: Node3D
var native: Object
var _document := {}
var _selected := 0
var _document_id := ""
var _revision := -1
var _previous_idle_mode := false

func _ready() -> void:
	# Android owns editor navigation, including unsaved changes.
	get_tree().quit_on_go_back = false
	_previous_idle_mode = OS.low_processor_usage_mode
	OS.low_processor_usage_mode = true
	viewport = View.instantiate()
	add_child(viewport)
	viewport.object_selected.connect(_notify_selected)
	viewport.placement_requested.connect(_notify_placement)
	viewport.move_requested.connect(_notify_move)
	if Engine.has_singleton(BRIDGE):
		native = Engine.get_singleton(BRIDGE)
		native.connect("document_changed", _document_changed)
		native.connect("viewport_command", _command)
		native.viewport_ready()

func _exit_tree() -> void:
	OS.low_processor_usage_mode = _previous_idle_mode
	if is_instance_valid(viewport) and viewport.get_parent() == null:
		viewport.free()

func _document_changed(source: String, selected_id: int, document_id: String, revision: int) -> void:
	if document_id.is_empty() or revision <= _revision:
		return
	var value: Variant = JSON.parse_string(source)
	if value is Dictionary and viewport.apply_document(value, selected_id, revision):
		_document = value
		_selected = selected_id
		_document_id = document_id
		_revision = revision

func _command(action: String, value: String) -> void:
	if action == "preview":
		_preview(value == "true")
		return
	if action == "move":
		if value in ["off", "free", "snap"]:
			viewport.set_move_enabled(value != "off", 0.25 if value == "snap" else 0.0)
		return
	if active_game != null:
		return
	match action:
		"arm":
			viewport.set_placement_enabled(value == "true")
		"drop":
			var options: Variant = JSON.parse_string(value)
			if options is Dictionary:
				var x: Variant = options.get("x")
				var y: Variant = options.get("y")
				if (x is float or x is int) and (y is float or y is int) and is_finite(x) and is_finite(y) and x >= 0 and x < 1 and y >= 0 and y < 1:
					viewport.place_at(Vector2(x, y) * get_viewport().get_visible_rect().size)
		"view": viewport.choose_view(value)
		"focus": viewport.focus_selected()
		"grid": viewport.set_grid_visible(value == "true")

func _preview(start: bool) -> void:
	if start and active_game == null:
		var game := Play.new()
		if not game.configure(_document):
			game.free()
			_notify_preview(false)
			return
		viewport.set_placement_enabled(false)
		remove_child(viewport)
		active_game = game
		OS.low_processor_usage_mode = false
		add_child(game)
		_notify_preview(true)
	elif not start and active_game != null:
		remove_child(active_game)
		active_game.queue_free()
		active_game = null
		OS.low_processor_usage_mode = true
		add_child(viewport)
		viewport.apply_document(_document, _selected, _revision)
		_notify_preview(false)

func _notify_selected(id: int) -> void:
	if is_instance_valid(native):
		native.object_selected(id)

func _notify_placement(x: float, y: float, z: float) -> void:
	if is_instance_valid(native):
		native.placement_requested(JSON.stringify([x,y,z]))

func _notify_move(id: int, revision: int, local: Vector3) -> void:
	if is_instance_valid(native) and active_game == null and id == _selected and revision == _revision and not _document_id.is_empty():
		native.move_requested(_document_id, revision, id, JSON.stringify([local.x, local.y, local.z]))

func _notify_preview(running: bool) -> void:
	if is_instance_valid(native):
		native.preview_changed(running)
