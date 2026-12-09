extends SceneTree
## Invoke on unpacked Java-generated point-light.zip, using real collection and runtime.
const CAMERA_POSITION := Vector3(6, 3, -4)
const LIGHT_POSITION := Vector3(-2, 3, 5)

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var entry: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	if entry == null:
		return _fail("The ZIP does not have a runnable main scene.")
	var host := entry.instantiate()
	root.add_child(host)
	await process_frame
	var runner = host.get_node("SceneRunner")
	var basis := Basis.from_euler(Vector3(-23, 37, 8) * PI / 180.0)
	for id: int in [1, 2, 3, 4, 1]:
		if not runner.switch_scene(id) or runner.runtime == null:
			return _fail("Could not open ZIP scene %d: %s" % [id, runner.last_error])
		await physics_frame
		await physics_frame
		var actual_camera := root.get_camera_3d()
		if not is_instance_valid(actual_camera) or not actual_camera.global_position.is_equal_approx(CAMERA_POSITION) \
				or not actual_camera.global_basis.is_equal_approx(basis):
			return _fail("Scene %d: creating, hiding or disabling Light changed the active camera." % id)
		var glb: Node3D = runner.runtime.renderer.get_node(3)
		if not is_instance_valid(glb) or glb.get_node_or_null("ImportedModel") == null:
			return _fail("Scene %d: prepared GLB did not load." % id)
		var anchor: Node3D = runner.runtime.renderer.get_node(2)
		var light: OmniLight3D = null
		if is_instance_valid(anchor):
			light = anchor.get_node_or_null("PointLight") as OmniLight3D
			if not anchor.find_children("*", "MeshInstance3D", true, false).is_empty():
				return _fail("Scene %d: editor-only light marker leaked into the actual ZIP game." % id)
		if id == 1:
			if not is_instance_valid(light) or not light.is_visible_in_tree() \
					or not light.global_position.is_equal_approx(LIGHT_POSITION) \
					or not light.light_color.is_equal_approx(Color("#FF3322")) \
					or not is_equal_approx(light.light_energy, 2.75) \
					or not is_equal_approx(light.omni_range, 9.5) or light.shadow_enabled:
				return _fail("Scene %d: authored light lacks its exact runtime location/color/intensity/range." % id)
		elif is_instance_valid(light):
			return _fail("Scene %d: inactive/hidden/absent light must not yield a runtime light node." % id)
		var ray := PhysicsRayQueryParameters3D.create(LIGHT_POSITION + Vector3.LEFT, LIGHT_POSITION + Vector3.RIGHT)
		if not runner.runtime.get_world_3d().direct_space_state.intersect_ray(ray).is_empty():
			return _fail("Scene %d: point light gained a physics collision body." % id)
	print("PASS: real ZIP light, exact runtime values, no marker or collider, disabled/hidden/absent, unchanged camera and GLB.")
	quit(0)

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
