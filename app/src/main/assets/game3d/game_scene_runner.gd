extends Node
## Renderer-neutral lifecycle for a whole validated game project. Every visit
## executes a private ScenePlaytest clone; no play state is written back.
## The owner supplies all project/scene controls. Call transition methods from
## normal input or deferred calls, not inside a physics body-entered callback.

signal scene_changed(id: int, scene_name: String)
signal stopped

const Collection = preload("scene_collection.gd")
const Playtest = preload("scene_playtest.gd")
const Graph = preload("scene_graph.gd")
const ModelLoader = preload("glb_static_model_loader.gd")
const CharacterLoader = preload("glb_character_loader.gd")
const HudOverlay = preload("scene_hud_overlay.gd")
# Briefly suppress arrival-triggered automatic transitions after changing or
# restarting a scene. HUD presses are independent and never delayed.
const TRIGGER_SETTLE_PHYSICS_FRAMES := 8
const BUNDLE_MODELS := "res://game3d-models/"
const BUNDLE_CHARACTER_MODELS := "res://game3d-character-models/"

var last_error := ""

var current_scene_id: int:
	get:
		return _active_id if is_instance_valid(_active) else 0

var current_scene_name: String:
	get:
		return _active_name if is_instance_valid(_active) else ""

var runtime: Node3D:
	get:
		return _active if is_instance_valid(_active) else null

var _project: RefCounted
var _active: Node3D
var _active_id := 0
var _active_name := ""
var _changing := false
var _generation := 0
var _switch_pending := false
var _trigger_guard_until := 0
var _asset_resolver: Callable
var _image_source: Callable
var _character_model_source: Callable

## Opening is atomic: malformed projects leave the running scene intact.
func open_project(snapshot: Dictionary, asset_resolver: Callable = Callable(),
		image_source: Callable = Callable(), character_model_source: Callable = Callable(), start_scene_id: int = 0) -> bool:
	last_error = ""
	if _changing:
		return _reject("Uma troca de cena já está em andamento.")
	var collection := Collection.new()
	if not collection.load_snapshot(snapshot):
		return _reject("Coleção de cenas 3D inválida.")
	return _activate(collection, collection.initial_id() if start_scene_id == 0 else start_scene_id, asset_resolver, image_source, character_model_source)

## Optional hook for a standalone host carrying a bundled SceneCollection.
## The caller names the trusted resource; loading uses the collection's bounded
## parser and does not need a second runtime or special export-only scene logic.
func open_bundle(path: String, asset_resolver: Callable = Callable()) -> bool:
	last_error = ""
	if _changing or path.is_empty():
		return _reject("Caminho do projeto 3D inválido.")
	var collection := Collection.new()
	if not collection.open(path):
		return _reject("Não foi possível abrir as cenas 3D exportadas.")
	var source := asset_resolver if asset_resolver.is_valid() else _read_bundled_asset
	return _activate(collection, collection.initial_id(), source, HudOverlay.read_bundled_image, _read_bundled_character_model)

## Detached metadata in project order, retained while stopped.
func list_scenes() -> Array:
	return [] if _project == null else _project.list_scenes()

## Picking the active scene again does not reset its game state.
func switch_scene(id: int) -> bool:
	last_error = ""
	if _changing or _project == null or id <= 0:
		return _reject("Selecione uma cena válida para jogar.")
	return id == current_scene_id or _activate(_project, id, _asset_resolver, _image_source, _character_model_source)

## Restart only the current scene, not the project's initial scene.
func restart_current() -> bool:
	last_error = ""
	var id := current_scene_id
	if _changing or id <= 0:
		return _reject("Não há cena ativa para reiniciar.")
	return _activate(_project, id, _asset_resolver, _image_source, _character_model_source)

## Stop gameplay immediately. Labels and scene IDs remain available for resume.
func stop() -> void:
	if _changing or _active_id == 0:
		return
	_changing = true
	_remove_active()
	_changing = false
	stopped.emit()

func _reject(message: String) -> bool:
	last_error = message
	return false

func _activate(collection: RefCounted, id: int, source: Callable, image_source: Callable,
		character_model_source: Callable) -> bool:
	var document: Dictionary = collection.read_scene(id)
	if document.is_empty():
		return _reject("Cena 3D não encontrada.")
	var label := ""
	for entry: Dictionary in collection.list_scenes():
		if entry.id == id:
			label = entry.name
			break
	if label.is_empty():
		return _reject("Nome da cena 3D inválido.")

	var candidate := Playtest.new()
	if not candidate.configure(document, null, source, image_source, character_model_source):
		var error := candidate.last_error
		candidate.free()
		return _reject(error)

	var replacing := is_instance_valid(_active)
	_changing = true
	_remove_active()
	_trigger_guard_until = Engine.get_physics_frames() + TRIGGER_SETTLE_PHYSICS_FRAMES if replacing else 0
	_project = collection
	_asset_resolver = source
	_image_source = image_source
	_character_model_source = character_model_source
	_active = candidate
	_active_id = id
	_active_name = label
	candidate.name = "SceneRuntime"
	var sender := candidate.get_instance_id()
	candidate.scene_switch_requested.connect(_queue_scene_switch.bind(sender))
	candidate.scene_restarted.connect(_on_runtime_restart.bind(sender))
	add_child(candidate)
	_changing = false
	scene_changed.emit(id, label)
	return true

func _is_current_sender(sender: int) -> bool:
	return is_instance_valid(_active) and sender == _active.get_instance_id()

func _on_runtime_restart(sender: int) -> void:
	if _is_current_sender(sender):
		_generation += 1
		_switch_pending = false
		_trigger_guard_until = Engine.get_physics_frames() + TRIGGER_SETTLE_PHYSICS_FRAMES

func _queue_scene_switch(id: int, event: String, sender: int) -> void:
	if (_changing or _switch_pending or not _is_current_sender(sender) or id <= 0 or id == _active_id
			or event not in ["button_press", "trigger_enter", "trigger_exit"]):
		return
	if event != "button_press" and Engine.get_physics_frames() < _trigger_guard_until:
		return
	_switch_pending = true
	# Signals can originate during physics. Never detach or attach collision
	# objects until the engine has finished dispatching the current frame.
	_apply_scene_switch.call_deferred(id, sender, _generation)

func _apply_scene_switch(id: int, sender: int, generation: int) -> void:
	if generation != _generation or not _is_current_sender(sender):
		return
	_switch_pending = false
	if not switch_scene(id) and is_instance_valid(_active):
		_active.actor.show_program_message("Não foi possível trocar de cena: " + last_error)

## Only content-addressed objects in the export's fixed resource tree can
## be read, and the playtest verifies the bytes match the digest before use.
func _read_bundled_asset(digest: String) -> PackedByteArray:
	return _read_glb(digest, BUNDLE_MODELS, ModelLoader.MAX_FILE)

func _read_bundled_character_model(digest: String) -> PackedByteArray:
	return _read_glb(digest, BUNDLE_CHARACTER_MODELS, CharacterLoader.MAX_FILE)

func _read_glb(digest: String, directory: String, maximum: int) -> PackedByteArray:
	if not Graph.is_model_asset_id(digest):
		return PackedByteArray()
	var file := FileAccess.open(directory + digest + ".glb", FileAccess.READ)
	if file == null:
		return PackedByteArray()
	var size := file.get_length()
	if size < 28 or size > maximum:
		file.close()
		return PackedByteArray()
	var bytes := file.get_buffer(size)
	file.close()
	return bytes if bytes.size() == size else PackedByteArray()

func _remove_active() -> void:
	_generation += 1
	_switch_pending = false
	var previous := _active
	_active = null
	_active_id = 0
	_active_name = ""
	if is_instance_valid(previous):
		# Detach before staging the next game: camera, HUD, colliders and input
		# leave the viewport now, regardless of when queued deletion completes.
		remove_child(previous)
		previous.queue_free()
