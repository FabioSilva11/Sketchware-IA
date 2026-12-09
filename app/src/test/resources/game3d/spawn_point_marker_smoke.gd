extends SceneTree

const Renderer = preload("res://game3d/editor_scene_renderer.gd")
const SPAWN := {"id": 1, "parent_id": 0, "shape": "spawn_point", "active": false, "visible": true, "locked": false,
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
	renderer.rebuild(world, [SPAWN])
	var node := renderer.get_node(1)
	_check(node != null, "inactive spawn point has an editor anchor")
	if node != null:
		_check(node.visible and node.get_node_or_null("SpawnPointMarker") is MeshInstance3D, "inactive spawn point has a visible pin")
		_check(node.find_children("*", "Camera3D").is_empty(), "marker never becomes viewport camera")
		_check(renderer.local_bounds(1) is AABB and renderer.select(1), "marker has selection bounds")
		_check(renderer.pick(view, view.unproject_position(node.global_position)) == 1, "pin is selectable by ray")
		_check(not renderer.set_live_scale(1, Vector3.ONE * 2), "spawn point does not resize")
		var pin := node.get_node_or_null("SpawnPointMarker") as MeshInstance3D
		if pin != null:
			_check(pin.mesh.surface_get_material(0).albedo_color == Color("#adb2c4"), "inactive pin has a neutral tint")
	var enabled := SPAWN.duplicate()
	enabled.active = true
	renderer.rebuild(world, [enabled])
	node = renderer.get_node(1)
	if node != null:
		var pin := node.get_node_or_null("SpawnPointMarker") as MeshInstance3D
		_check(pin != null and pin.mesh.surface_get_material(0).albedo_color == Color("#90e673"), "active spawn pin is green")
	for key in ["visible", "locked"]:
		var item := SPAWN.duplicate()
		item[key] = key == "locked"
		renderer.rebuild(world, [item])
		_check(not renderer.select(1), "cannot select marker when " + key + " blocks interaction")

	renderer.set_editor_markers(false)
	var active := SPAWN.duplicate()
	active.active = true
	renderer.rebuild(world, [active])
	node = renderer.get_node(1)
	_check(node != null, "runtime preserves spawn point transform anchor")
	if node != null:
		_check(node.global_position.is_equal_approx(Vector3(2, 3, -1)), "runtime anchor keeps authored position")
		_check(node.rotation_degrees.is_equal_approx(Vector3(-18, 23, 0)), "runtime anchor keeps authored rotation")
		_check(not node.visible and node.get_child_count() == 0, "runtime has no marker, camera or collider child")
		_check(renderer.local_bounds(1) == null and not renderer.select(1), "runtime anchor is not pickable")
	if _errors == 0:
		print("PASS: spawn point editor marker, picking, flags and invisible runtime anchor.")
	quit(0 if _errors == 0 else 1)

func _check(passed: bool, message: String) -> void:
	if not passed:
		printerr("FAIL: ", message)
		_errors += 1
