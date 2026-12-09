extends SceneTree

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var entry: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	var host := entry.instantiate()
	root.add_child(host)
	await physics_frame
	await physics_frame
	var runner = host.get_node("SceneRunner")
	if runner.runtime == null or not _ray(runner, 0.75).is_empty():
		printerr("The old scene should not have a GLB collider: ", runner.last_error, " ray: ", _ray(runner,0.75) if runner.runtime != null else "no runtime")
		quit(1)
		return
	if not runner.switch_scene(2):
		printerr("Could not load the scene with a GLB box: ", runner.last_error)
		quit(1)
		return
	await physics_frame
	await physics_frame
	var hit := _ray(runner, 0.75)
	if hit.is_empty() or not is_equal_approx(hit.position.x, -1.0) or not _ray(runner, 1.6).is_empty():
		printerr("The authored GLB box should stop a ray at x=-1 and clear above 1.5m: ", hit)
		quit(1)
		return
	print("PASS: real physics collision in exported project, correct box width and height; old GLBs non-solid.")
	quit(0)

func _ray(runner: Node, y: float) -> Dictionary:
	var q := PhysicsRayQueryParameters3D.create(Vector3(-2, y, 4), Vector3(2, y, 4))
	if is_instance_valid(runner.runtime.actor.player):
		q.exclude = [runner.runtime.actor.player.get_rid()]
	return runner.runtime.get_world_3d().direct_space_state.intersect_ray(q)
