extends SceneTree
func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var entry: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	var host := entry.instantiate()
	root.add_child(host)
	await process_frame
	var runner = host.get_node("SceneRunner")
	for scene in [1, 2]:
		if scene == 2 and not runner.switch_scene(scene):
			return _fail("Could not switch scenes")
		var runtime = runner.runtime
		var anchor: Node3D = runtime.renderer.get_node(1)
		var indexed: Vector3 = anchor.position
		if indexed.z != 0 or not runtime.actor._jump_button.is_visible_in_tree():
			return _fail("The authored HUD button must exist and not move anything before press")
		runtime.actor._jump_button.button_down.emit()
		for n in range(4):
			await physics_frame
		if not anchor.position.is_equal_approx(indexed + Vector3(0, 0, 8 if scene == 1 else 3)):
			return _fail("Source-button displacement incorrect in scene %s: %s" % [scene, anchor.position])
		runtime.actor.restart()
		for n in range(4):
			await physics_frame
		if not anchor.position.is_equal_approx(indexed):
			return _fail("Restart did not return to source-on-start position")
	print("PASS: real ZIP runs modern Add Source and appended legacy button code once per UI press; switch and restart are isolated.")
	quit(0)

func _fail(message: String) -> void:
	printerr(message)
	quit(1)
