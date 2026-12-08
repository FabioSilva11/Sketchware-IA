extends RefCounted
## Editor-only camera navigation. The game camera has independent state.

const VIEWS := {
	"front": Vector3.BACK, "back": Vector3.FORWARD,
	"left": Vector3.LEFT, "right": Vector3.RIGHT,
	"top": Vector3.UP, "bottom": Vector3.DOWN,
}
const MIN_DISTANCE := 1.25
const MAX_DISTANCE := 100.0
const MIN_SIZE := 0.8
const MAX_SIZE := 140.0

var focus := Vector3.ZERO
var mode := "perspective"
var distance := 12.0
var size := 11.0
var yaw := 0.79
var pitch := 0.67
var _camera: Camera3D
var _source: Camera3D

func attach(camera: Camera3D) -> void:
	_camera = camera
	_apply()

func choose_view(key: String, source: Camera3D = null) -> bool:
	if key != "perspective" and key != "orthographic" and key != "camera" and not VIEWS.has(key):
		return false
	if key == "camera" and (not is_instance_valid(source) or source == _camera or not source.is_inside_tree()):
		return false
	mode = key
	_source = source if key == "camera" else null
	_apply()
	return true

func set_focus(point: Vector3) -> void:
	if not point.is_finite():
		return
	focus = point
	_apply()

func orbit(delta: Vector2) -> void:
	if not delta.is_finite() or mode == "camera":
		return
	if VIEWS.has(mode):
		var from_direction: Vector3 = VIEWS[mode]
		yaw = atan2(from_direction.x, from_direction.z)
		pitch = asin(from_direction.y)
		mode = "orthographic"
	yaw = wrapf(yaw - delta.x * 0.007, -PI, PI)
	pitch = clampf(pitch + delta.y * 0.007, -1.50, 1.50)
	_apply()

func pan(pixel_delta: Vector2, content_height: float) -> void:
	if not is_instance_valid(_camera) or mode == "camera" or not pixel_delta.is_finite() or not is_finite(content_height) or content_height <= 1.0:
		return
	var height := size
	if _camera.projection == Camera3D.PROJECTION_PERSPECTIVE:
		height = 2.0 * distance * tan(deg_to_rad(_camera.fov * 0.5))
	var step := height / content_height
	var basis := _camera.global_basis
	focus += (basis.x * -pixel_delta.x + basis.y * pixel_delta.y) * step
	_apply()

func zoom(factor: float) -> void:
	if mode == "camera" or not is_finite(factor) or factor <= 0.0:
		return
	if mode == "perspective":
		distance = clampf(distance / factor, MIN_DISTANCE, MAX_DISTANCE)
	else:
		size = clampf(size / factor, MIN_SIZE, MAX_SIZE)
	_apply()

func _apply() -> void:
	if not is_instance_valid(_camera) or not _camera.is_inside_tree():
		return
	if mode == "camera" and is_instance_valid(_source):
		_camera.global_transform = _source.global_transform
		_camera.projection = _source.projection
		_camera.size = _source.size
		_camera.fov = _source.fov
		_camera.near = _source.near
		_camera.far = _source.far
		return
	var direction: Vector3 = VIEWS.get(mode, Vector3(sin(yaw) * cos(pitch), sin(pitch), cos(yaw) * cos(pitch)))
	var up := Vector3.FORWARD if absf(direction.dot(Vector3.UP)) > 0.99 else Vector3.UP
	_camera.projection = Camera3D.PROJECTION_PERSPECTIVE if mode == "perspective" else Camera3D.PROJECTION_ORTHOGONAL
	_camera.fov = 60.0
	_camera.size = size
	_camera.near = 0.05
	_camera.far = 200.0
	_camera.global_position = focus + direction * distance
	_camera.look_at(focus, up)
