extends RefCounted
## One captured move gesture. Never mutates the scene graph or rendered node.

const AxisProjection = preload("editor_move_gizmo.gd")
const Graph = preload("scene_graph.gd")

var _projection := AxisProjection.new()
var _pointer := -1
var _id := 0
var _revision := -1
var _start := Vector3.ZERO

func begin(camera: Camera3D, pointer_id: int, selected_id: int, revision: int,
		world_origin: Vector3, screen: Vector2, local: Vector3, parent_inverse: Basis,
		snap: float) -> bool:
	if _id != 0 or camera == null or selected_id <= 0 or revision < 0:
		return false
	if not screen.is_finite() or not world_origin.is_finite() or not _valid_local(local):
		return false
	if not is_finite(snap) or snap < 0.0 or parent_inverse.determinant() == 0.0:
		return false
	if not _projection.begin(camera, world_origin, screen, local, parent_inverse):
		return false
	_projection.snap_step = snap
	_pointer = pointer_id
	_id = selected_id
	_revision = revision
	_start = local
	return true

func axis() -> int:
	return _projection.axis

## Optional, transient gizmo feedback. Never write this value into document state.
func proposal(pointer_id: int, screen: Vector2) -> Variant:
	if _id == 0 or pointer_id != _pointer or not screen.is_finite():
		return null
	var candidate := _projection.local_position(screen)
	return candidate if _valid_local(candidate) else null

## Consume the gesture exactly once when its captured pointer is released.
func finish(pointer_id: int, selected_id: int, revision: int, screen: Vector2) -> Dictionary:
	if _id == 0 or pointer_id != _pointer:
		return {}
	var result := {}
	if selected_id == _id and revision == _revision:
		var candidate: Variant = proposal(pointer_id, screen)
		if candidate is Vector3 and not _start.is_equal_approx(candidate):
			result = {"id": _id, "revision": _revision, "position": candidate}
	cancel()
	return result

func cancel() -> void:
	_projection.reset()
	_id = 0
	_pointer = -1
	_revision = -1

func _valid_local(value: Vector3) -> bool:
	return value.is_finite() and maxf(absf(value.x), maxf(absf(value.y), absf(value.z))) <= Graph.MAX_POSITION
