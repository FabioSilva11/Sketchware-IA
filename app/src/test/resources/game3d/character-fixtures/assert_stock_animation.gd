# SPDX-License-Identifier: CC0-1.0
extends SceneTree
## Stock Godot import/pose smoke. No Sketchware loader or Android UI involved.

func _initialize() -> void:
	call_deferred("_run")

func _expect(condition: bool, detail: String) -> bool:
	if not condition:
		push_error(detail)
		quit(1)
	return condition

func _run() -> void:
	var args := OS.get_cmdline_user_args()
	if not _expect(args.size() == 1, "Usage: -- /absolute/path/boneco_articulado.glb"):
		return
	var bytes := FileAccess.get_file_as_bytes(args[0])
	if not _expect(not bytes.is_empty(), "Fixture GLB is missing or empty"):
		return
	var importer := GLTFDocument.new()
	var state := GLTFState.new()
	if not _expect(importer.append_from_buffer(bytes, "", state) == OK, "Stock GLB import failed"):
		return
	var scene := importer.generate_scene(state) as Node3D
	if not _expect(scene != null, "Stock Godot did not generate a 3D scene"):
		return
	root.add_child(scene)
	var rigs := scene.find_children("*", "Skeleton3D", true, false)
	var players := scene.find_children("*", "AnimationPlayer", true, false)
	var models := scene.find_children("*", "MeshInstance3D", true, false)
	if not _expect(rigs.size() == 1 and players.size() == 1 and models.size() == 1, "Expected one rig, one player, one mesh"):
		return
	var rig := rigs[0] as Skeleton3D
	var model := models[0] as MeshInstance3D
	var player := players[0] as AnimationPlayer
	var arm := rig.find_bone("Braco")
	if not _expect(rig.get_bone_count() == 2 and arm >= 0 and model.skin != null and model.skin.get_bind_count() == 2, "Expected two skin binds and an arm bone"):
		return
	if not _expect(model.mesh.get_surface_count() == 4, "Expected four colored surfaces"):
		return
	var colors := {}
	var weighted_to_arm := 0
	var weighted_to_base := 0
	for surface in range(model.mesh.get_surface_count()):
		var material := model.mesh.surface_get_material(surface) as StandardMaterial3D
		if not _expect(material != null, "Surface has no material"):
			return
		colors[material.albedo_color] = true
		var arrays := model.mesh.surface_get_arrays(surface)
		var bones: PackedInt32Array = arrays[Mesh.ARRAY_BONES]
		var weights: PackedFloat32Array = arrays[Mesh.ARRAY_WEIGHTS]
		if not _expect(not bones.is_empty() and bones.size() == weights.size(), "Surface lost skin data"):
			return
		for i in range(bones.size()):
			if weights[i] > 0.99:
				if bones[i] == arm:
					weighted_to_arm += 1
				else:
					weighted_to_base += 1
	if not _expect(colors.size() == 4 and weighted_to_arm > 0 and weighted_to_base > 0,
			"Expected four distinct colors and vertices weighted to both bones"):
		return
	if not _expect(player.has_animation("Parado") and player.has_animation("Andar"), "Missing Parado or Andar clip"):
		return
	player.play("Parado")
	player.seek(0.1, true)
	var idle_early := rig.get_bone_pose_rotation(arm)
	player.seek(0.6, true)
	var idle_late := rig.get_bone_pose_rotation(arm)
	player.play("Andar")
	player.seek(0.0, true)
	var early := rig.get_bone_pose_rotation(arm)
	player.seek(0.5, true)
	var late := rig.get_bone_pose_rotation(arm)
	if not _expect(idle_early.angle_to(idle_late) < 0.01 and early.angle_to(late) > 1.0, "Parado should hold; Andar should move the skinned arm"):
		return
	print("PASS: stock Godot GLB, two skin binds, four surfaces; Andar arm delta %.3f radians" % early.angle_to(late))
	scene.free()
	quit(0)
