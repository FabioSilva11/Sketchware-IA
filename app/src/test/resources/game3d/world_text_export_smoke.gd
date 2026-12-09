extends SceneTree
## Run against the actual Java-produced Godot ZIP.

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var scene: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	var host := scene.instantiate()
	root.add_child(host)
	await physics_frame
	await physics_frame
	var runtime: Node = host.get_node("SceneRunner").runtime
	if not is_instance_valid(runtime):
		return _fail("ZIP failed to load its initial scene")
	var anchor: Node3D = runtime.renderer.get_node(1)
	var label := anchor.get_node_or_null("WorldText") as Label3D if anchor != null else null
	if label == null or label.text != "Saída • Fase 1" or not label.global_position.is_equal_approx(Vector3(0, 1.5, -3)):
		return _fail("The player lost the authored caption, label type or transform")
	var world: World3D = runtime.get_world_3d()
	var through_text := PhysicsRayQueryParameters3D.create(Vector3(0, 1.65, -2), Vector3(0, 1.65, -4))
	if not world.direct_space_state.intersect_ray(through_text).is_empty():
		return _fail("World text added invisible physics")
	print("PASS: actual Java-produced ZIP opens the authored world label, correct caption and transform, no collision.")
	quit(0)

func _fail(message: String) -> void:
	printerr("FAIL: ", message)
	quit(1)
