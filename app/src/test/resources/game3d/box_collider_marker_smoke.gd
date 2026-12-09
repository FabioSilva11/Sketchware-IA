extends SceneTree

const Renderer = preload("res://game3d/editor_scene_renderer.gd")
const BOX := {"id": 1, "parent_id": 0, "shape": "collider_box", "active": true, "visible": true, "locked": false,
	"position": [1.0, 2.0, -3.0], "rotation": [0.0, 32.0, 0.0], "scale": [3.0, 1.5, 2.0]}
const UNIT_BOUNDS := AABB(Vector3(-0.5, -0.5, -0.5), Vector3.ONE)
var _errors := 0

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var world := Node3D.new()
	root.add_child(world)
	var view := Camera3D.new()
	world.add_child(view)
	view.position = Vector3(1, 2, 3)
	var renderer := Renderer.new()
	for flags: Vector3i in [Vector3i(1, 1, 0), Vector3i(0, 1, 0), Vector3i(1, 0, 0), Vector3i(1, 1, 1)]:
		var record := BOX.duplicate()
		record.active = bool(flags.x)
		record.visible = bool(flags.y)
		record.locked = bool(flags.z)
		renderer.rebuild(world, [record])
		var anchor := renderer.get_node(1)
		_check(anchor != null, "collider anchor exists")
		if anchor == null:
			continue
		var marker := anchor.get_node_or_null("BoxColliderMarker") as MeshInstance3D
		_check((marker != null) == record.visible, "marker only appears when visible")
		if marker != null:
			var mesh: ImmediateMesh = marker.mesh
			_check(mesh.get_surface_count() == 1 and marker.cast_shadow == GeometryInstance3D.SHADOW_CASTING_SETTING_OFF, "marker is a wireframe")
			_check(renderer.local_bounds(1) == UNIT_BOUNDS, "bounds are exact unit local AABB")
			var mat := mesh.surface_get_material(0) as StandardMaterial3D
			_check(mat.albedo_color == (Color("#79edcf") if record.active else Color("#adb2c4")), "inactive wire uses neutral color")
		var pickable: bool = record.visible and not record.locked
		_check((renderer.pick(view, view.unproject_position(anchor.global_position)) == 1) == pickable, "picking respects flags")
		_check(renderer.select(1) == pickable, "selection respects flags")
		_check(renderer.set_live_scale(1, Vector3(4, 3, 2)) == pickable, "standard resize works when editable")
		_check(renderer.set_live_position(1, Vector3(2, 3, -4)) == pickable, "standard move works when editable")
	renderer.set_editor_markers(false)
	renderer.rebuild(world, [BOX])
	var runtime_anchor := renderer.get_node(1)
	_check(runtime_anchor != null, "runtime anchor retained")
	if runtime_anchor != null:
		_check(not runtime_anchor.visible and runtime_anchor.get_child_count() == 0, "runtime anchor has no marker, geometry or collision")
		_check(runtime_anchor.position.is_equal_approx(Vector3(1, 2, -3)) and runtime_anchor.rotation_degrees.is_equal_approx(Vector3(0, 32, 0)) and runtime_anchor.scale.is_equal_approx(Vector3(3, 1.5, 2)), "runtime anchor preserves full pose and size")
		_check(renderer.local_bounds(1) == null and not renderer.select(1), "runtime anchor is not pickable")
	if _errors == 0:
		print("PASS: box collider wireframe, unit bounds, normal transforms and invisible runtime anchor.")
	quit(0 if _errors == 0 else 1)

func _check(passed: bool, message: String) -> void:
	if not passed:
		printerr("FAIL: ", message)
		_errors += 1
