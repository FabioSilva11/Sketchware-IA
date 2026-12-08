extends Node3D
## Renderer-only surface for an Android-hosted editor. No Godot widgets, document
## persistence or editor commands live here. The host supplies the committed
## SceneGraph v4 and controls selection (0 = none), placement, and Move mode.

signal object_selected(id: int)
signal placement_requested(x: float, y: float, z: float)
## Local position proposal only; the host owns validation and persistence.
signal move_requested(id: int, revision: int, position: Vector3)

const Graph = preload("res://game3d/scene_graph.gd")
const Renderer = preload("res://game3d/editor_scene_renderer.gd")
const WorkbenchCamera = preload("res://game3d/editor_camera.gd")
const MoveDrag = preload("res://game3d/native_move_drag.gd")
const DRAG_THRESHOLD := 8.0
const MOUSE_POINTER := -1

## An optional scene camera to look through when the native host chooses "camera".
@export var game_camera: Camera3D

var _renderer := Renderer.new()
var _navigation := WorkbenchCamera.new()
var _move_drag := MoveDrag.new()
var _move_enabled := false
var _snap_step := 0.0
var _revision := 0
var _pending_document: Dictionary = {}
var _pending_selection := 0
var _is_ready := false
var _grid_visible := true
var _placement_enabled := false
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
	if not _navigation.choose_view(key, game_camera):
		return false
	_cancel_move()
	return true

func focus_selected() -> bool:
	var id := _renderer.selected_id
	if id == 0 or _renderer.get_node(id) == null:
		return false
	_cancel_move()
	_navigation.set_focus(_renderer.node_world_position(id))
	return true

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
	if not _move_enabled or _placement_enabled or _navigation.mode == "camera":
		return
	# Renderer selection already excludes hidden, inactive and locked nodes,
	# including those under a hidden or locked parent.
	var id := _renderer.selected_id
	var node := _renderer.get_node(id)
	if node == null or not node.is_visible_in_tree():
		return
	var parent := node.get_parent_node_3d()
	var basis := parent.global_basis if parent != null else Basis.IDENTITY
	if not basis.is_finite() or basis.determinant() == 0.0:
		return
	_move_drag.begin(_camera, pointer, id, _revision, node.global_position, screen,
		node.position, basis.inverse(), _snap_step)

func _finish_move(pointer: int, screen: Vector2, canceled := false) -> void:
	if canceled or not screen.is_finite() or _first_point.distance_to(screen) < DRAG_THRESHOLD:
		_cancel_move()
		return
	var result := _move_drag.finish(pointer, _renderer.selected_id, _revision, screen)
	_moved = true
	if not result.is_empty():
		move_requested.emit(result.id, result.revision, result.position)

func _cancel_move() -> void:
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
	if _move_drag.axis() >= 0:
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
	if _move_drag.axis() >= 0:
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
		if _move_drag.axis() >= 0:
			return true
		if event.button_index == MOUSE_BUTTON_WHEEL_UP or event.button_index == MOUSE_BUTTON_WHEEL_DOWN:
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
		if _move_drag.axis() >= 0:
			_finish_move(MOUSE_POINTER, event.position)
			return true
		if event.button_index == MOUSE_BUTTON_LEFT and not _moved and _first_point.distance_to(event.position) < DRAG_THRESHOLD:
			_tap(event.position)
		return true
	return false

func _handle_mouse_motion(event: InputEventMouseMotion) -> bool:
	if not _touches.is_empty() or _mouse_button == MOUSE_BUTTON_NONE:
		return false
	if _move_drag.axis() >= 0:
		return true
	var delta := event.relative
	if not _moved:
		if _first_point.distance_to(event.position) < DRAG_THRESHOLD:
			return true
		_moved = true
		delta = event.position - _first_point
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
