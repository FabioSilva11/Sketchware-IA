extends SceneTree
## Exercises the Sketchware character profile, not stock bypass or Android.
const StaticLoader = preload("res://game3d/glb_static_model_loader.gd")
const CharacterLoader = preload("res://game3d/glb_character_loader.gd")

func _initialize() -> void:
	call_deferred("_run")

func _expect(condition: bool, detail: String) -> bool:
	if not condition:
		push_error(detail)
		quit(1)
	return condition

func _run() -> void:
	var args := OS.get_cmdline_user_args()
	if not _expect(args.size() == 1, "Expected fixture path"):
		return
	var bytes := FileAccess.get_file_as_bytes(args[0])
	var loader := CharacterLoader.new()
	var digest := loader.content_id(bytes)
	if not _expect(loader.instantiate(bytes, "0".repeat(64)) == null, "Accepted wrong hash"):
		return
	if not _expect(StaticLoader.new().instantiate(bytes, digest) == null, "Animated GLB changed static profile"):
		return
	if not _negative_profiles(loader, bytes):
		return
	var instance := loader.instantiate(bytes, digest)
	if not _expect(instance != null, "Character import failed: " + loader.last_error):
		return
	var player := instance.find_children("*", "AnimationPlayer", true, false)[0] as AnimationPlayer
	var rig := instance.find_children("*", "Skeleton3D", true, false)[0] as Skeleton3D
	root.add_child(instance)
	if not _expect(not player.is_playing(), "Animation must not start automatically"):
		return
	if not _expect(not loader.select_clip(instance, "not-in-model"), "Accepted unknown clip"):
		return
	if not _expect(loader.select_clip(instance, "Andar"), "Could not select explicit clip"):
		return
	var arm := rig.find_bone("Braco")
	player.seek(0.0, true)
	var early := rig.get_bone_pose_rotation(arm)
	player.seek(0.5, true)
	var late := rig.get_bone_pose_rotation(arm)
	if not _expect(early.angle_to(late) > 1.0, "Selected clip did not animate the arm"):
		return
	if not _expect(loader.select_clip(instance, "Parado"), "Could not select second clip"):
		return
	player.seek(0.0, true)
	var idle := rig.get_bone_pose_rotation(arm)
	player.seek(0.5, true)
	if not _expect(idle.angle_to(rig.get_bone_pose_rotation(arm)) < 0.01, "Idle clip changed pose"):
		return
	instance.free()
	print("PASS: two explicitly selected clips; malformed profiles and static path rejected")
	quit(0)


func _negative_profiles(loader: RefCounted, original: PackedByteArray) -> bool:
	var json_end := 20 + original.decode_u32(12)
	var doc: Dictionary = JSON.parse_string(original.slice(20, json_end).get_string_from_utf8())
	var bin := original.slice(json_end)
	var uris := doc.duplicate(true)
	uris.buffers[0].uri = "file:///external.bin"
	if not _rejects(loader, uris, bin, "external URI"):
		return false
	var duplicates := doc.duplicate(true)
	duplicates.animations[1].name = duplicates.animations[0].name
	if not _rejects(loader, duplicates, bin, "duplicate clip"):
		return false
	var target := doc.duplicate(true)
	target.animations[0].channels[0].target.node = 1
	if not _rejects(loader, target, bin, "non-bone animation target"):
		return false
	var transforms := doc.duplicate(true)
	transforms.animations[0].channels[0].target.path = "translation"
	if not _rejects(loader, transforms, bin, "unimplemented translation track"):
		return false
	var topology := doc.duplicate(true)
	topology.skins[0].joints[1] = topology.skins[0].joints[0]
	if not _rejects(loader, topology, bin, "duplicate joint"):
		return false
	var layouts := doc.duplicate(true)
	var inverse: int = layouts.skins[0].inverseBindMatrices
	layouts.accessors[inverse].byteOffset = 1000000
	if not _rejects(loader, layouts, bin, "out-of-bounds matrix accessor"):
		return false
	var issues := [
		["invalid joint index", doc.meshes[0].primitives[0].attributes.JOINTS_0, 0, 0xff],
		["non-unit weights", doc.meshes[0].primitives[0].attributes.WEIGHTS_0, 0, 0.4],
		["duplicate timestamps", doc.animations[0].samplers[0].input, 4, 0.0],
		["non-unit quaternion", doc.animations[0].samplers[0].output, 12, 0.1],
	]
	for issue: Array in issues:
		var accessor: Dictionary = doc.accessors[int(issue[1])]
		var view: Dictionary = doc.bufferViews[int(accessor.bufferView)]
		var at: int = 8 + int(view.get("byteOffset", 0)) + int(accessor.get("byteOffset", 0)) + int(issue[2])
		var malformed := bin.duplicate()
		if issue[3] is int:
			malformed.encode_u8(at, issue[3])
		else:
			malformed.encode_float(at, issue[3])
		if not _rejects(loader, doc, malformed, issue[0]):
			return false
	return true

func _rejects(loader: RefCounted, doc: Dictionary, bin: PackedByteArray, detail: String) -> bool:
	var malformed: PackedByteArray = loader._project_bytes(doc, bin)
	return _expect(loader.instantiate(malformed, loader.content_id(malformed)) == null, "Accepted " + detail)
