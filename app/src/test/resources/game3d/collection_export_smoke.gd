extends SceneTree
## Run in the extracted ZIP produced by GodotSceneCollectionArchiveTest.main.

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var startup: String = ProjectSettings.get_setting("application/run/main_scene")
	var entry: PackedScene = load(startup)
	if entry == null:
		printerr("Exported startup scene is missing.")
		quit(1)
		return
	var host := entry.instantiate()
	root.add_child(host)
	var runner = host.get_node("SceneRunner")
	var path := "res://scene-collection-v1.json"
	var saved_before := FileAccess.get_file_as_string(path)
	if runner.current_scene_id != 2 or runner.current_scene_name != "Cena inicial":
		printerr("Export did not boot the defined initial scene.")
		quit(1)
		return
	if runner.list_scenes().size() != 2 or _object_pos(runner) != Vector3(5, 0, 0):
		printerr("Both exported scenes or the initial program are missing.")
		quit(1)
		return
	if not runner.switch_scene(1) or runner.current_scene_id != 1 or _object_pos(runner) != Vector3.ZERO:
		printerr("Runtime scene switching did not load the first scene independently.")
		quit(1)
		return
	if FileAccess.get_file_as_string(path) != saved_before:
		printerr("Runtime mutated the bundled collection.")
		quit(1)
		return
	print("Exported collection boot/program/archive: PASS")
	quit(0)

func _object_pos(runner: Node) -> Vector3:
	var object: Node3D = runner.runtime.renderer.get_node(1)
	return object.position if object != null else Vector3.INF
