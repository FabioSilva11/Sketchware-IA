extends SceneTree

const Renderer = preload("res://game3d/editor_scene_renderer.gd")
const CAMERA := {"id": 1, "parent_id": 0, "shape": "camera", "active": false, "visible": true, "locked": false,
	"position": [2.0, 3.0, -1.0], "rotation": [-18.0, 23.0, 0.0], "scale": [1.0, 1.0, 1.0]}
var _errors := 0

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var world := Node3D.new()
	root.add_child(world)
	var view := Camera3D.new()
	world.add_child(view)
	view.position = Vector3(2, 3, 3)

	var renderer := Renderer.new()
	renderer.rebuild(world, [CAMERA])
	var node := renderer.get_node(1)
	_check(node != null, "inactive camera has an editor anchor")
	if node != null:
		_check(node.visible and node.get_node_or_null("CameraMarker") is MeshInstance3D, "inactive camera has a visible frustum")
		_check(node.find_children("*", "Camera3D").is_empty(), "marker never becomes viewport camera")
		_check(renderer.local_bounds(1) is AABB and renderer.select(1), "marker has selection bounds")
		_check(renderer.pick(view, view.unproject_position(node.global_position)) == 1, "frustum is selectable by ray")
		_check(not renderer.set_live_scale(1, Vector3.ONE * 2), "camera does not resize")
	for key in ["visible", "locked"]:
		var item := CAMERA.duplicate()
		item[key] = key == "locked"
		renderer.rebuild(world, [item])
		_check(not renderer.select(1), "cannot select marker when " + key + " blocks interaction")

	renderer.set_editor_markers(false)
	var active := CAMERA.duplicate()
	active.active = true
	renderer.rebuild(world, [active])
	node = renderer.get_node(1)
	_check(node != null, "runtime preserves camera transform anchor")
	if node != null:
		_check(node.global_position.is_equal_approx(Vector3(2, 3, -1)), "runtime anchor keeps authored position")
		_check(node.rotation_degrees.is_equal_approx(Vector3(-18, 23, 0)), "runtime anchor keeps authored rotation")
		_check(not node.visible and node.get_child_count() == 0, "runtime has no marker, camera or collider child")
		_check(renderer.local_bounds(1) == null and not renderer.select(1), "runtime anchor is not pickable")
	if _errors == 0:
		print("PASS: camera editor marker, picking, flags and invisible runtime anchor.")
	quit(0 if _errors == 0 else 1)

func _check(passed: bool, message: String) -> void:
	if not passed:
		printerr("FAIL: ", message)
		_errors += 1
