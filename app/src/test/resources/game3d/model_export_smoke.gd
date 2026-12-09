extends SceneTree

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var entry: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	var host := entry.instantiate()
	root.add_child(host)
	await process_frame
	var runner = host.get_node("SceneRunner")
	if not _model_ok(runner) or not runner.switch_scene(2) or not _model_ok(runner):
		printerr("The portable GLB was not loaded in both scenes: " + runner.last_error)
		quit(1)
		return
	print("PASS: Godot loaded the verified mesh from the actual ZIP in both scenes.")
	quit(0)

func _model_ok(runner: Node) -> bool:
	if runner.runtime == null:
		return false
	var anchor: Node3D = runner.runtime.renderer.get_node(4)
	return is_instance_valid(anchor) and anchor.get_node_or_null("ImportedModel") != null
