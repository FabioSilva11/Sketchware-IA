extends SceneTree
## Run from an extracted Game3DAuthoredFloorExportSmoke ZIP.
func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var scene: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	if scene == null:
		return _fail("Missing exported main scene.")
	var app := scene.instantiate()
	root.add_child(app)
	await process_frame
	var runner := app.get_node("SceneRunner")
	for id: int in [1, 2, 1]:
		if not runner.switch_scene(id):
			return _fail("Could not open the saved scene.")
		await physics_frame
		await physics_frame
		var runtime: Node3D = runner.runtime
		if runtime.actor.has_node("Terrain"):
			return _fail("The exported game inherited the demo floor.")
		var world := runtime.get_world_3d().direct_space_state
		var q := PhysicsRayQueryParameters3D.create(Vector3(0, 3, 0), Vector3(0, -4, 0))
		var hit := world.intersect_ray(q)
		if id == 1 and not hit.is_empty():
			return _fail("Blank exported scene has collision.")
		if id == 2 and (hit.is_empty() or not is_equal_approx(hit.position.y, -1.975)):
			return _fail("Authored floor was not preserved in the exported scene.")
	print("PASS: real export has no hidden floor in the blank scene and retains only the floor authored in scene 2.")
	quit(0)

func _fail(message: String) -> void:
	push_error(message)
	quit(1)
