extends SceneTree
## Run against the actual Java-produced and unpacked standalone-collider.zip.

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var entry: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	if entry == null:
		return _fail("Standalone ZIP main scene is missing.")
	var host := entry.instantiate()
	root.add_child(host)
	await process_frame
	var runner = host.get_node("SceneRunner")
	for id: int in [1, 2, 3, 1]:
		if not runner.switch_scene(id) or runner.runtime == null:
			return _fail("Cannot run scene %d: %s" % [id, runner.last_error])
		var runtime: Node3D = runner.runtime
		await physics_frame
		await physics_frame
		if not _preserved(runtime):
			return _fail("Scene %d lost existing platform collision, camera, light, character or GLB." % id)
		var anchor: Node3D = runtime.renderer.get_node(5)
		if is_instance_valid(anchor) and not anchor.find_children("*", "MeshInstance3D", true, false).is_empty():
			return _fail("Editor collider wireframe leaked into runtime scene %d." % id)
		var at_original := _ray(runtime, 5.0)
		if id != 1:
			if not at_original.is_empty():
				return _fail("Inactive or hidden collider leaked into physics scene %d." % id)
			continue
		if not _expected_box(at_original, Vector3(4,1,5)):
			return _fail("Nonuniform rotated box was not hit at its expected near X face: %s" % at_original)
		if not _ray(runtime, 5.75).is_empty():
			return _fail("Rotated collider is too broad on Z.")
		runtime.actor._jump_button.button_down.emit()
		for frame in range(5):
			await physics_frame
		if not _ray(runtime, 5).is_empty() or not _expected_box(_ray(runtime, 10), Vector3(4,1,10)):
			return _fail("Visual Move XYZ block did not translate the collider body and clear the old area.")
		if not _preserved(runtime):
			return _fail("Collider motion moved unrelated platform/lighting/camera/GLB.")
		runtime.actor.restart()
		for frame in range(5):
			await physics_frame
		if not _expected_box(_ray(runtime, 5), Vector3(4,1,5)) or not _ray(runtime, 10).is_empty():
			return _fail("Restart did not restore the original collider position.")
	print("PASS: actual ZIP rotated nonuniform BoxShape3D, authored movement, restart, disabled/no marker; existing components preserved.")
	quit(0)

func _expected_box(hit: Dictionary, origin: Vector3) -> bool:
	if hit.is_empty() or not is_equal_approx(hit.position.x, 2.0) or not hit.collider is StaticBody3D:
		return false
	var body: StaticBody3D = hit.collider
	var children := body.find_children("*", "CollisionShape3D", false, false)
	if children.size() != 1:
		return false
	var shape := (children.front() as CollisionShape3D).shape
	return shape is BoxShape3D and shape.size.is_equal_approx(Vector3(1,2,4)) \
		and body.global_position.is_equal_approx(origin) \
		and body.global_basis.is_equal_approx(Basis(Vector3.UP, PI / 2))

func _ray(runtime: Node3D, z: float) -> Dictionary:
	var q := PhysicsRayQueryParameters3D.create(Vector3(1,1,z), Vector3(7,1,z))
	return runtime.get_world_3d().direct_space_state.intersect_ray(q)

func _preserved(runtime: Node3D) -> bool:
	var camera := root.get_camera_3d()
	var light_anchor: Node3D = runtime.renderer.get_node(2)
	var light := light_anchor.get_node_or_null("PointLight") as OmniLight3D
	var glb: Node3D = runtime.renderer.get_node(4)
	var down := PhysicsRayQueryParameters3D.create(Vector3(-8,3,5), Vector3(-8,0.5,5))
	var platform := runtime.get_world_3d().direct_space_state.intersect_ray(down)
	return is_instance_valid(camera) and camera.global_position.is_equal_approx(Vector3(6,3,-4)) \
		and is_instance_valid(light) and is_equal_approx(light.light_energy, 1.4) \
		and glb.get_node_or_null("ImportedModel") != null and is_instance_valid(runtime.actor.player) \
		and not platform.is_empty()

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
