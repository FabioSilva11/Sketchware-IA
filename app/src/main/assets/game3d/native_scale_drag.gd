extends RefCounted
## Projects one captured pointer onto a model-local scale axis. The authoritative edit belongs to Android.
const AxisProjection = preload("editor_move_gizmo.gd")
const Graph = preload("scene_graph.gd")

var _projection := AxisProjection.new()
var id := 0
var original := Vector3.ONE
var _pointer := -1
var _revision := -1

func begin(camera: Camera3D, pointer: int, id_value: int, revision: int, origin: Vector3,
		screen: Vector2, local: Vector3, directions: Array) -> bool:
	if id != 0 or id_value <= 0 or revision < 0 or not local.is_finite() or not origin.is_finite():
		return false
	if not _projection.begin(camera, origin, screen, local, Basis.IDENTITY, directions, true):
		return false
	id = id_value
	_revision = revision
	_pointer = pointer
	original = local
	return true

func proposal(pointer: int, screen: Vector2) -> Variant:
	if id == 0 or pointer != _pointer or not screen.is_finite():
		return null
	var result := original
	var axis := _projection.axis
	result[axis] = clampf(original[axis] + _projection.along_axis(screen), Graph.MIN_SCALE, Graph.MAX_SCALE)
	return result

func finish(pointer: int, selected_id: int, revision: int, screen: Vector2) -> Dictionary:
	if selected_id != id or revision != _revision:
		return {}
	var candidate: Variant = proposal(pointer, screen)
	return {"id": id, "revision": revision, "scale": candidate} if candidate is Vector3 and not original.is_equal_approx(candidate) else {}

func cancel() -> void:
	id = 0
	_revision = -1
	_pointer = -1
	_projection.reset()
