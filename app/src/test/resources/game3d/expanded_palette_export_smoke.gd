extends SceneTree

func _initialize() -> void:
	call_deferred("_verify")

func _verify() -> void:
	var entry: PackedScene = load(ProjectSettings.get_setting("application/run/main_scene"))
	var host := entry.instantiate()
	root.add_child(host)
	await physics_frame
	var runner = host.get_node("SceneRunner")
	if runner.runtime == null:
		printerr("Could not load native palette project: ", runner.last_error)
		quit(1)
		return
	var ramp_id := FileAccess.get_file_as_string("res://ramp-id.txt").to_int()
	var ramp: Node3D = runner.runtime.renderer.get_node(ramp_id)
	var prism: Node3D = runner.runtime.renderer.get_node(ramp_id + 1)
	var hemisphere: Node3D = runner.runtime.renderer.get_node(ramp_id + 2)
	var group: Node3D = runner.runtime.renderer.get_node(ramp_id + 3)
	var ids: Dictionary = runner.runtime._solid_states
	if ramp == null or prism == null or hemisphere == null or group == null or ramp.position != Vector3(3, 1, 2) or not ids.has(ramp_id) or not ids.has(ramp_id + 1) or not ids.has(ramp_id + 2) or ids.has(ramp_id + 3):
		printerr("Palette nodes, runtime meshes/collision, or native block movement did not survive export.")
		quit(1)
		return
	print("PASS: exported Godot scene renders the new meshes, applies three colliders, and executes the authored block program.")
	quit(0)
