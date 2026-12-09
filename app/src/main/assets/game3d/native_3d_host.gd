extends Node3D
## Android embedding adapter. All editors, panels and menus are native Android views.
const View = preload("native_3d_viewport.tscn")
const Play = preload("scene_playtest.gd")
const SceneRunner = preload("game_scene_runner.gd")
const Collection = preload("scene_collection.gd")
const Graph = preload("scene_graph.gd")
const BRIDGE := "Sketchware3DViewport"
const PLAYTEST_BRIDGE := "Sketchware3DPlaytest"
var viewport: Node3D
var active_game: Node3D
var _immersive_runner: Node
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
	if Engine.has_singleton(PLAYTEST_BRIDGE):
		var playtest := Engine.get_singleton(PLAYTEST_BRIDGE)
		var source: String = playtest.collection_json()
		var selected_id := 0
		if source.is_empty():
			source = playtest.scene_json()
		else:
			selected_id = int(playtest.preview_scene_id())
		if not _start_immersive(source, _read_native_model.bind(playtest), _read_native_image.bind(playtest), _read_native_character.bind(playtest), selected_id):
			playtest.playtest_failed()
		return
	OS.low_processor_usage_mode = true
	viewport = View.instantiate()
	add_child(viewport)
	viewport.object_selected.connect(_notify_selected)
	viewport.placement_requested.connect(_notify_placement)
	viewport.move_requested.connect(_notify_move)
	viewport.scale_requested.connect(_notify_scale)
	if Engine.has_singleton(BRIDGE):
		native = Engine.get_singleton(BRIDGE)
		viewport.set_asset_resolver(_read_native_model.bind(native))
		viewport.set_surface_texture_source(_read_native_image.bind(native))
		viewport.set_character_model_source(_read_native_character.bind(native))
		native.connect("document_changed", _document_changed)
		native.connect("viewport_command", _command)
		native.viewport_ready()

# A bound host function is introspectable even when a platform plugin dispatches
# its registered Java methods dynamically instead of exposing ordinary bindings.
func _read_native_model(id: String, source: Object) -> PackedByteArray:
	if not is_instance_valid(source):
		return PackedByteArray()
	var value: Variant = source.model_bytes(id)
	if value is PackedByteArray:
		return value
	push_warning("O plugin Android não retornou os dados do modelo GLB.")
	return PackedByteArray()

func _read_native_image(id: String, format: String, source: Object) -> PackedByteArray:
	if not is_instance_valid(source):
		return PackedByteArray()
	var value: Variant = source.image_bytes(id, format)
	return value if value is PackedByteArray else PackedByteArray()

func _read_native_character(id: String, source: Object) -> PackedByteArray:
	if not is_instance_valid(source):
		return PackedByteArray()
	var value: Variant = source.character_bytes(id)
	return value if value is PackedByteArray else PackedByteArray()

func _start_immersive(source: String, resolver: Callable = Callable(), image_source: Callable = Callable(),
                      character_model_source: Callable = Callable(), selected_id: int = 0) -> bool:
	if active_game != null or source.length() > Collection.FILE_LIMIT or source.to_utf8_buffer().size() > Collection.FILE_LIMIT:
		return false
	var parser := JSON.new()
	if parser.parse(source) != OK or not parser.data is Dictionary:
		return false
	if parser.data.get("format") == Collection.FORMAT:
		var runner := SceneRunner.new()
		add_child(runner)
		if not runner.open_project(parser.data, resolver, image_source, character_model_source, selected_id):
			push_warning(runner.last_error)
			runner.free()
			return false
		_immersive_runner = runner
		active_game = runner.runtime
		runner.scene_changed.connect(_immersive_scene_changed)
		OS.low_processor_usage_mode = false
		return true
	if selected_id != 0 or source.to_utf8_buffer().size() > Graph.MAX_JSON_BYTES:
		return false
	var game := Play.new()
	if not game.configure(parser.data, null, resolver, image_source, character_model_source):
		push_warning(game.last_error)
		game.free()
		return false
	OS.low_processor_usage_mode = false
	active_game = game
	add_child(game)
	return true

func _immersive_scene_changed(_id: int, _label: String) -> void:
	active_game = _immersive_runner.runtime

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
	if action == "scale":
		if value in ["off", "free"]:
			viewport.set_scale_enabled(value == "free")
		return
	if action == "move":
		if value in ["off", "off_snap", "free", "snap"]:
			viewport.set_move_enabled(value in ["free", "snap"], 0.25 if value.ends_with("snap") else 0.0)
		return
	if active_game != null:
		return
	match action:
		"navigation_lock":
			if value in ["true", "false"]:
				viewport.set_navigation_locked(value == "true")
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
		if not game.configure(_document, null, _read_native_model.bind(native), _read_native_image.bind(native), _read_native_character.bind(native)):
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

func _notify_scale(id: int, revision: int, local: Vector3) -> void:
	if is_instance_valid(native) and active_game == null and id == _selected and revision == _revision and not _document_id.is_empty():
		native.scale_requested(_document_id, revision, id, JSON.stringify([local.x, local.y, local.z]))

func _notify_preview(running: bool) -> void:
	if is_instance_valid(native):
		native.preview_changed(running)
