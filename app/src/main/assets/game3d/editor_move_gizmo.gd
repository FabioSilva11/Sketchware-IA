extends RefCounted
## Axis hit-testing and projected dragging. World axes match the colors drawn by the renderer.
const AXES := [Vector3.RIGHT, Vector3.UP, Vector3.BACK]
const HANDLE_LENGTH := 1.1
const MIN_AXIS_PIXELS := 16.0
const HIT_PIXELS := 12.0

var axis := -1
var _unit_screen := Vector2.ZERO
var _pixels_per_unit := 0.0
var _start := Vector2.ZERO
var _local_start := Vector3.ZERO
var _world_to_parent := Basis.IDENTITY
var snap_step := 0.0

func begin(camera: Camera3D, origin: Vector3, pointer: Vector2, local: Vector3, parent_inverse: Basis,
		directions: Array = AXES, tips_only := false) -> bool:
	axis = -1
	if not camera.is_inside_tree() or camera.is_position_behind(origin) or not parent_inverse.is_finite():
		return false
	var projected := camera.unproject_position(origin)
	var closest := 20.0 if tips_only else HIT_PIXELS
	for i in range(3):
		var tip: Vector3 = origin + directions[i] * HANDLE_LENGTH
		if camera.is_position_behind(tip):
			continue
		var end := camera.unproject_position(tip)
		var segment := end - projected
		var length := segment.length()
		if length < MIN_AXIS_PIXELS:
			continue
		var unit := segment / length
		var along := (pointer - projected).dot(unit)
		if not tips_only and (along < minf(16.0, length * 0.45) or along > length + HIT_PIXELS):
			continue
		var edge := end if tips_only else projected + unit * clampf(along, 0.0, length)
		var separation := edge.distance_to(pointer)
		if separation < closest:
			closest = separation
			axis = i
			_unit_screen = unit
			_pixels_per_unit = length / HANDLE_LENGTH
	if axis < 0:
		return false
	_start = pointer
	_local_start = local
	_world_to_parent = parent_inverse
	return true

func local_position(pointer: Vector2) -> Vector3:
	if axis < 0 or not pointer.is_finite():
		return _local_start
	var displacement := along_axis(pointer)
	if snap_step > 0.0:
		displacement = snappedf(displacement, snap_step)
	return _local_start + _world_to_parent * AXES[axis] * displacement

func along_axis(pointer: Vector2) -> float:
	return (pointer - _start).dot(_unit_screen) / _pixels_per_unit if axis >= 0 else 0.0

func reset() -> void:
	axis = -1
