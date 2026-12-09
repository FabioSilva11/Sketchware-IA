extends SceneTree

const Renderer = preload("res://game3d/editor_scene_renderer.gd")
const LIGHT := {"id": 1, "parent_id": 0, "shape": "point_light", "active": true, "visible": true, "locked": false,
	"position": [2.0, 3.0, -1.0], "rotation": [0.0, 0.0, 0.0], "scale": [1.0, 1.0, 1.0],
	"point_light": {"color": "#FF3520", "energy": 2.5, "range": 7.5}}
var _errors := 0

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var world := Node3D.new()
	root.add_child(world)
	var view := Camera3D.new()
	world.add_child(view)
	view.position = Vector3(2, 3, 3)
	view.make_current()
	var sun := DirectionalLight3D.new()
	world.add_child(sun)
	var renderer := Renderer.new()
	for markers: bool in [true, false]:
		renderer.set_editor_markers(markers)
		for flags: Vector3i in [Vector3i(1, 1, 0), Vector3i(0, 1, 0), Vector3i(1, 0, 0), Vector3i(1, 1, 1)]:
			var record := LIGHT.duplicate(true)
			record.active = bool(flags.x)
			record.visible = bool(flags.y)
			record.locked = bool(flags.z)
			renderer.rebuild(world, [record])
			var anchor := renderer.get_node(1)
			_check(anchor != null, "light anchor exists for " + str(flags))
			if anchor == null:
				continue
			var marker := anchor.get_node_or_null("LightMarker") as MeshInstance3D
			var light := anchor.get_node_or_null("PointLight") as OmniLight3D
			_check((marker != null) == (markers and record.visible), "marker is editor-only and obeys visibility")
			_check((light != null) == (record.active and record.visible), "real light respects flags, not marker mode")
			if light != null:
				_check(light.light_color.is_equal_approx(Color("#FF3520")), "light color preserved")
				_check(is_equal_approx(light.light_energy, 2.5) and is_equal_approx(light.omni_range, 7.5), "energy and range preserved")
				_check(not light.shadow_enabled and light.global_position.is_equal_approx(Vector3(2, 3, -1)), "light uses authored position with shadows off")
			var pickable: bool = markers and record.visible and not record.locked
			_check((renderer.pick(view, view.unproject_position(anchor.global_position)) == 1) == pickable, "ray picking follows editor flags")
			_check(not renderer.set_live_scale(1, Vector3.ONE * 2), "light does not resize")
			_check(anchor.find_children("*", "CollisionObject3D").is_empty(), "light has no collision")
			_check(world.get_viewport().get_camera_3d() == view and sun.get_parent() == world, "authored light preserves current camera and sun")
	if _errors == 0:
		print("PASS: OmniLight3D properties, inactive/hidden/locked flags, pickable editor marker and runtime without geometry.")
	quit(0 if _errors == 0 else 1)

func _check(passed: bool, message: String) -> void:
	if not passed:
		printerr("FAIL: ", message)
		_errors += 1
