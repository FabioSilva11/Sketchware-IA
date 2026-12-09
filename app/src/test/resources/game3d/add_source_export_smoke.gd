extends SceneTree

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var entry: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	var host := entry.instantiate()
	root.add_child(host)
	await process_frame
	var runner := host.get_node("SceneRunner")
	if not _correct(runner, Vector3(2, 7, 0)) or not runner.switch_scene(2) or not _correct(runner, Vector3(2, 0, 0)):
		printerr("Add Source did not execute in visual block order: ", runner.last_error)
		quit(1)
		return
	print("PASS: Godot executes a lowered Add Source already nested in a visual loop; legacy script also ran.")
	quit(0)

func _correct(runner: Node, expected: Vector3) -> bool:
	if runner.runtime == null:
		return false
	var anchor: Node3D = runner.runtime.renderer.get_node(1)
	return is_instance_valid(anchor) and anchor.position.is_equal_approx(expected)
