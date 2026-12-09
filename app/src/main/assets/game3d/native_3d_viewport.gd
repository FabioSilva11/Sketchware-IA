extends Node3D
## Renderer-only surface for an Android-hosted editor. No Godot widgets, document
## persistence or editor commands live here. The host supplies the committed
## SceneGraph v4 and controls selection (0 = none), placement, and Move mode.

signal object_selected(id: int)
signal placement_requested(x: float, y: float, z: float)
## Local position proposal only; the host owns validation and persistence.
signal move_requested(id: int, revision: int, position: Vector3)
signal scale_requested(id: int, revision: int, local_scale: Vector3)

const Graph = preload("res://game3d/scene_graph.gd")
const Renderer = preload("res://game3d/editor_scene_renderer.gd")
const WorkbenchCamera = preload("res://game3d/editor_camera.gd")
const MoveDrag = preload("res://game3d/native_move_drag.gd")
const ScaleDrag = preload("res://game3d/native_scale_drag.gd")
const DRAG_THRESHOLD := 8.0
const MOUSE_POINTER := -1

## An optional scene camera to look through when the native host chooses "camera".
@export var game_camera: Camera3D

var _renderer := Renderer.new()
var _last_model_error := ""
var _navigation := WorkbenchCamera.new()
var _move_drag := MoveDrag.new()
var _move_enabled := false
var _scale_drag := ScaleDrag.new()
var _scale_enabled := false
var _snap_step := 0.0
var _revision := 0
var _pending_document: Dictionary = {}
var _pending_selection := 0
var _is_ready := false
var _grid_visible := true
var _placement_enabled := false
var _navigation_locked := false
var _body_id := 0
var _body_pointer := MOUSE_POINTER
var _body_plane := Plane()
var _body_grab := Vector3.ZERO
var _body_local := Vector3.ZERO
var _body_parent_inverse := Basis.IDENTITY
var _touches: Dictionary = {}
var _first_point := Vector2.ZERO
var _moved := false
var _mouse_button := MOUSE_BUTTON_NONE

@onready var _camera: Camera3D = $WorkbenchCamera
@onready var _grid: MeshInstance3D = $Grid
@onready var _world: Node3D = $SceneObjects

func _ready() -> void:
	_is_ready = true
	_navigation.attach(_camera)
	_grid.visible = _grid_visible
	if not _pending_document.is_empty():
		_render_document(_pending_document, _pending_selection)
		_pending_document.clear()

func set_asset_resolver(resolver: Callable) -> void:
	_renderer.set_asset_resolver(resolver)

func set_surface_texture_source(resolver: Callable) -> void:
	_renderer.set_surface_texture_source(resolver)

func set_character_model_source(resolver: Callable) -> void:
	_renderer.set_character_model_source(resolver)

## Reject malformed documents without changing the displayed scene.
func apply_document(doc: Dictionary, selected_id: int, revision: int = 0) -> bool:
	var graph := Graph.new()
	if revision < 0 or not graph.load_snapshot(doc):
		return false
	_cancel_move()
	_revision = revision
	if _is_ready:
		_render_document(graph.snapshot(), selected_id)
	else:
		_pending_document = graph.snapshot()
		_pending_selection = selected_id
	return true

func choose_view(key: String) -> bool:
	if _navigation_locked or not _navigation.choose_view(key, game_camera):
		return false
	_cancel_move()
	return true

func focus_selected() -> bool:
	var id := _renderer.selected_id
	if _navigation_locked or id == 0 or _renderer.get_node(id) == null:
		return false
	_cancel_move()
	_navigation.set_focus(_renderer.node_world_position(id))
	return true

## Locks only the editing camera. Never use the gameplay camera or a scene flag.
func set_navigation_locked(locked: bool) -> void:
	if _navigation_locked != locked:
		_clear_gestures()
		_navigation_locked = locked

func set_grid_visible(visible_value: bool) -> void:
	_grid_visible = visible_value
	if _is_ready:
		_grid.visible = _grid_visible

## A successful ground tap consumes one armed placement. A cancelled gesture
## or a ray parallel to the ground leaves it armed until the host disarms it.
func set_placement_enabled(enabled: bool) -> void:
	if enabled:
		_cancel_move()
	_placement_enabled = enabled

## The host explicitly enables Move. Default input keeps its existing behavior.
func set_move_enabled(enabled: bool, snap_step: float = 0.0) -> void:
	var next_snap := snap_step if is_finite(snap_step) and snap_step >= 0.0 else 0.0
	if _move_enabled != enabled or _snap_step != next_snap:
		_cancel_move()
	_move_enabled = enabled
	_snap_step = next_snap

func set_scale_enabled(enabled: bool) -> void:
	if _scale_enabled != enabled:
		_cancel_move()
	_scale_enabled = enabled
	_renderer.use_scale_handles(enabled)

## Screen is in this Godot viewport's coordinates, not the Android screen.
## Emit an unsnapped world-space hit; the document owner applies any snapping.
func place_at(screen: Vector2) -> bool:
	if not _usable_point(screen):
		return false
	var source := _camera.project_position(screen, _camera.near)
	var end := _camera.project_position(screen, _camera.far)
	var result: Variant = Plane(Vector3.UP, 0.0).intersects_segment(source, end)
	if not result is Vector3 or not result.is_finite():
		return false
	if absf(result.x) > Graph.MAX_POSITION or absf(result.z) > Graph.MAX_POSITION:
		return false
	_cancel_move()
	_placement_enabled = false
	placement_requested.emit(result.x, 0.0, result.z)
	return true

func _render_document(doc: Dictionary, selected_id: int) -> void:
	_renderer.rebuild(_world, doc.objects)
	var errors := _renderer.model_load_errors()
	errors.merge(_renderer.surface_texture_load_errors())
	var first := "" if errors.is_empty() else str(errors.values()[0])
	if not first.is_empty() and first != _last_model_error:
		push_warning(first)
	_last_model_error = first
	_renderer.select(selected_id)

func _usable_point(point: Vector2) -> bool:
	return _is_ready and point.is_finite() and get_viewport().get_visible_rect().has_point(point)

func _tap(point: Vector2) -> void:
	if not _usable_point(point):
		return
	if _placement_enabled:
		place_at(point)
	else:
		object_selected.emit(_renderer.pick(_camera, point))

func _begin_move(pointer: int, screen: Vector2) -> void:
	if not (_move_enabled or _scale_enabled or _navigation_locked) or _placement_enabled or _navigation.mode == "camera":
		return
	# Renderer selection already excludes hidden, inactive and locked nodes,
	# including those under a hidden or locked parent.
	var id := _renderer.selected_id
	var node := _renderer.get_node(id)
	if node == null or not node.is_visible_in_tree():
		return
	if _scale_enabled and _scale_drag.begin(_camera, pointer, id, _revision, node.global_position, screen,
			node.scale, _renderer.scale_directions(id)):
		return
	var parent := node.get_parent_node_3d()
	var basis := parent.global_basis if parent != null else Basis.IDENTITY
	if not basis.is_finite() or basis.determinant() == 0.0:
		return
	var inverse := basis.inverse()
	if _move_enabled and _move_drag.begin(_camera, pointer, id, _revision, node.global_position, screen,
			node.position, inverse, _snap_step):
		return
	# A body drag never changes selection before obtaining the revision: Java
	# will accept move proposals only for the current selected document/ID.
	if not _navigation_locked or _renderer.pick(_camera, screen) != id:
		return
	var forward := _camera.global_basis.z
	var normal := Vector3.UP
	# Front/side views make the ground edge-on. Use their visible world plane.
	if absf(forward.y) < 0.2:
		normal = Vector3.RIGHT if absf(forward.x) > absf(forward.z) else Vector3.BACK
	var plane := Plane(normal, node.global_position)
	var grab: Variant = _body_hit(screen, plane)
	if not grab is Vector3 or not inverse.is_finite():
		return
	_body_id = id
	_body_pointer = pointer
	_body_plane = plane
	_body_grab = grab
	_body_local = node.position
	_body_parent_inverse = inverse

func _body_hit(screen: Vector2, plane: Plane) -> Variant:
	var result: Variant = plane.intersects_segment(
		_camera.project_position(screen, _camera.near), _camera.project_position(screen, _camera.far))
	return result if result is Vector3 and result.is_finite() else null

func _body_proposal(screen: Vector2) -> Variant:
	if not screen.is_finite():
		return null
	var hit: Variant = _body_hit(screen, _body_plane)
	if not hit is Vector3:
		return null
	var delta: Vector3 = hit - _body_grab
	if _snap_step > 0.0:
		delta = delta.snapped(Vector3.ONE * _snap_step)
	var position := _body_local + _body_parent_inverse * delta
	if not position.is_finite():
		return null
	return position if maxf(absf(position.x), maxf(absf(position.y), absf(position.z))) <= Graph.MAX_POSITION else null

func _finish_move(pointer: int, screen: Vector2, canceled := false) -> void:
	if _body_id != 0:
		var id := _body_id
		var original := _body_local
		var crossed_threshold := _moved
		var candidate: Variant = null
		if (not canceled and pointer == _body_pointer and screen.is_finite()
				and _first_point.distance_to(screen) >= DRAG_THRESHOLD):
			candidate = _body_proposal(screen)
		_cancel_move()
		if candidate is Vector3 and not original.is_equal_approx(candidate):
			move_requested.emit(id, _revision, candidate)
		# A new tap on the selected object must still reopen its properties
		# when it did not cross the movement threshold.
		elif not canceled and not crossed_threshold and _first_point.distance_to(screen) < DRAG_THRESHOLD:
			_tap(screen)
		return
	if canceled or not screen.is_finite() or _first_point.distance_to(screen) < DRAG_THRESHOLD:
		_cancel_move()
		return
	if _scale_drag.id != 0:
		var scale_result := _scale_drag.finish(pointer, _renderer.selected_id, _revision, screen)
		_cancel_move()
		if not scale_result.is_empty():
			scale_requested.emit(scale_result.id, scale_result.revision, scale_result.scale)
		return
	var result := _move_drag.finish(pointer, _renderer.selected_id, _revision, screen)
	_moved = true
	if not result.is_empty():
		move_requested.emit(result.id, result.revision, result.position)

func _drag_active() -> bool:
	return _move_drag.axis() >= 0 or _scale_drag.id != 0 or _body_id != 0

func _update_transform(pointer: int, screen: Vector2) -> void:
	if _body_id != 0:
		_moved = true
		if pointer == _body_pointer:
			var position: Variant = _body_proposal(screen)
			if position is Vector3:
				_renderer.set_live_position(_body_id, position)
		return
	var candidate: Variant = _scale_drag.proposal(pointer, screen)
	if candidate is Vector3:
		_renderer.set_live_scale(_scale_drag.id, candidate)

func _cancel_move() -> void:
	if _body_id != 0:
		_renderer.set_live_position(_body_id, _body_local)
		_body_id = 0
		_moved = true
	if _scale_drag.id != 0:
		_renderer.set_live_scale(_scale_drag.id, _scale_drag.original)
		_scale_drag.cancel()
		_moved = true
	if _move_drag.axis() >= 0:
		_move_drag.cancel()
		_moved = true

func _input(event: InputEvent) -> void:
	if not _is_ready:
		return
	if event is InputEventScreenTouch:
		if _handle_touch(event):
			get_viewport().set_input_as_handled()
	elif event is InputEventScreenDrag:
		if _handle_drag(event):
			get_viewport().set_input_as_handled()
	elif event.device != InputEvent.DEVICE_ID_EMULATION:
		if event is InputEventMouseButton and _handle_mouse_button(event):
			get_viewport().set_input_as_handled()
		elif event is InputEventMouseMotion and _handle_mouse_motion(event):
			get_viewport().set_input_as_handled()

func _handle_touch(event: InputEventScreenTouch) -> bool:
	if event.pressed:
		if not _usable_point(event.position) or _touches.has(event.index):
			return false
		_touches[event.index] = event.position
		if _touches.size() == 1:
			# Real touch takes precedence over a pending mouse gesture.
			_cancel_move()
			_mouse_button = MOUSE_BUTTON_NONE
			_first_point = event.position
			_moved = false
			_begin_move(event.index, event.position)
		else:
			_cancel_move()
			_moved = true
		return true
	if not _touches.has(event.index):
		return false
	_touches.erase(event.index)
	if _drag_active():
		_finish_move(event.index, event.position, event.canceled)
		return true
	if _touches.is_empty() and not _moved and not event.canceled and _first_point.distance_to(event.position) < DRAG_THRESHOLD:
		_tap(event.position)
	elif event.canceled:
		_moved = true
	return true

func _handle_drag(event: InputEventScreenDrag) -> bool:
	if not _touches.has(event.index) or not event.position.is_finite():
		return false
	var before: Vector2 = _touches[event.index]
	_touches[event.index] = event.position
	if _drag_active():
		if _first_point.distance_to(event.position) >= DRAG_THRESHOLD:
			_update_transform(event.index, event.position)
		return true
	if _navigation_locked:
		if _first_point.distance_to(event.position) >= DRAG_THRESHOLD:
			_moved = true
		return true
	if _touches.size() == 1:
		if _moved:
			_navigation.orbit(event.position - before)
		elif _first_point.distance_to(event.position) >= DRAG_THRESHOLD:
			_moved = true
			_navigation.orbit(event.position - _first_point)
	elif _touches.size() == 2:
		var other := Vector2.ZERO
		for index: int in _touches:
			if index != event.index:
				other = _touches[index]
		_navigation.pan((event.position - before) * 0.5, get_viewport().get_visible_rect().size.y)
		var previous_distance := before.distance_to(other)
		var distance := event.position.distance_to(other)
		if previous_distance > 3.0 and distance > 3.0:
			_navigation.zoom(clampf(distance / previous_distance, 0.5, 2.0))
	return true

func _handle_mouse_button(event: InputEventMouseButton) -> bool:
	if not _touches.is_empty():
		return false
	if event.pressed and _usable_point(event.position):
		if _drag_active():
			return true
		if event.button_index == MOUSE_BUTTON_WHEEL_UP or event.button_index == MOUSE_BUTTON_WHEEL_DOWN:
			if not _navigation_locked:
				_navigation.zoom(1.1 if event.button_index == MOUSE_BUTTON_WHEEL_UP else 1.0 / 1.1)
			return true
		if event.button_index in [MOUSE_BUTTON_LEFT, MOUSE_BUTTON_MIDDLE, MOUSE_BUTTON_RIGHT]:
			_mouse_button = event.button_index
			_first_point = event.position
			_moved = false
			if event.button_index == MOUSE_BUTTON_LEFT:
				_begin_move(MOUSE_POINTER, event.position)
			return true
	elif not event.pressed and _mouse_button != MOUSE_BUTTON_NONE and event.button_index == _mouse_button:
		_mouse_button = MOUSE_BUTTON_NONE
		if _drag_active():
			_finish_move(MOUSE_POINTER, event.position)
			return true
		if event.button_index == MOUSE_BUTTON_LEFT and not _moved and _first_point.distance_to(event.position) < DRAG_THRESHOLD:
			_tap(event.position)
		return true
	return false

func _handle_mouse_motion(event: InputEventMouseMotion) -> bool:
	if not _touches.is_empty() or _mouse_button == MOUSE_BUTTON_NONE:
		return false
	if _drag_active():
		if _first_point.distance_to(event.position) >= DRAG_THRESHOLD:
			_update_transform(MOUSE_POINTER, event.position)
		return true
	var delta := event.relative
	if not _moved:
		if _first_point.distance_to(event.position) < DRAG_THRESHOLD:
			return true
		_moved = true
		delta = event.position - _first_point
	if _navigation_locked:
		return true
	if _mouse_button == MOUSE_BUTTON_MIDDLE or event.shift_pressed:
		_navigation.pan(delta, get_viewport().get_visible_rect().size.y)
	else:
		_navigation.orbit(delta)
	return true

func _notification(what: int) -> void:
	if what == NOTIFICATION_APPLICATION_FOCUS_OUT:
		_clear_gestures()

func _exit_tree() -> void:
	_clear_gestures()

func _clear_gestures() -> void:
	_cancel_move()
	_touches.clear()
	_mouse_button = MOUSE_BUTTON_NONE
	_moved = true
