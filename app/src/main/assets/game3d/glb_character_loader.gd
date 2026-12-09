extends RefCounted
## Separate, deliberately small, embedded GLB profile for an animated cosmetic
## character. Does not change the existing scene-model (static) import path.

const StaticLoader = preload("glb_static_model_loader.gd")
const MAX_FILE := 2 * 1024 * 1024
const MAX_JOINTS := 16
const MAX_CLIPS := 8
const MAX_KEYS := 128
const MAX_DURATION := 12.0
const MAX_VERTICES := 4096
const MAX_NODES := MAX_JOINTS + 2
const ROOT_FIELDS := ["asset", "scene", "scenes", "nodes", "meshes", "accessors", "bufferViews",
	"buffers", "materials", "textures", "images", "samplers", "skins", "animations"]

var last_error := ""
var _static := StaticLoader.new()

func content_id(bytes: PackedByteArray) -> String:
	return _static.content_id(bytes)

func instantiate(bytes: PackedByteArray, expected_id: String) -> Node3D:
	last_error = ""
	if bytes.size() < 28 or bytes.size() > MAX_FILE or expected_id.is_empty() or content_id(bytes) != expected_id:
		return _reject("Tamanho ou identificador do GLB de personagem inválido.")
	var clip_names := _validate(bytes)
	if clip_names.is_empty():
		return _reject("GLB incompatível com o perfil de personagem animado.")
	var document := GLTFDocument.new()
	var state := GLTFState.new()
	state.handle_binary_image = GLTFState.HANDLE_BINARY_EMBED_AS_UNCOMPRESSED
	if document.append_from_buffer(bytes, "", state) != OK:
		return _reject("O Godot não conseguiu importar o personagem GLB.")
	var generated := document.generate_scene(state)
	if not generated is Node3D:
		if is_instance_valid(generated):
			generated.free()
		return _reject("O GLB não gerou um personagem 3D.")
	var node := generated as Node3D
	var rigs := node.find_children("*", "Skeleton3D", true, false)
	var meshes := node.find_children("*", "MeshInstance3D", true, false)
	var player := _player(node)
	if rigs.size() != 1 or meshes.size() != 1 or player == null or player.get_animation_list().size() != clip_names.size():
		node.free()
		return _reject("Rig, malha ou clipes gerados são incompatíveis.")
	var rig := rigs[0] as Skeleton3D
	var mesh := meshes[0] as MeshInstance3D
	if mesh.skin == null or rig.get_bone_count() != mesh.skin.get_bind_count():
		node.free()
		return _reject("A pele gerada não corresponde ao esqueleto.")
	for clip: String in clip_names:
		if not player.has_animation(clip):
			node.free()
			return _reject("O nome de um clipe não foi preservado.")
	player.autoplay = ""
	return node

func clip_names(instance: Node3D) -> PackedStringArray:
	var player := _player(instance)
	return player.get_animation_list() if player != null else PackedStringArray()

func reset_visual(instance: Node3D) -> void:
	var player := _player(instance)
	if player == null:
		return
	player.stop()
	for rig: Skeleton3D in instance.find_children("*", "Skeleton3D", true, false):
		rig.reset_bone_poses()

func has_clip(instance: Node3D, clip: String) -> bool:
	var player := _player(instance)
	return player != null and not clip.is_empty() and player.has_animation(clip)

func select_clip(instance: Node3D, clip: String) -> bool:
	var player := _player(instance)
	if player == null or clip.is_empty() or not player.has_animation(clip):
		return false
	player.play(clip)
	return true

func restart_clip(instance: Node3D, clip: String) -> bool:
	if not select_clip(instance, clip):
		return false
	_player(instance).seek(0.0, true)
	return true

func _player(instance: Node3D) -> AnimationPlayer:
	if not is_instance_valid(instance):
		return null
	var players := instance.find_children("*", "AnimationPlayer", true, false)
	return players[0] as AnimationPlayer if players.size() == 1 else null

func _reject(message: String) -> Node3D:
	last_error = message
	return null

func _int(value: Variant, lo: int, hi: int) -> bool:
	return _static._integer(value, lo, hi)

func _only(value: Variant, allowed: Array) -> bool:
	if not value is Dictionary:
		return false
	for key: String in value:
		if key not in allowed:
			return false
	return true

func _name(value: Variant) -> bool:
	if not value is String or value.is_empty() or value.length() > 32:
		return false
	for index in range(value.length()):
		var code: int = value.unicode_at(index)
		if not ((code >= 65 and code <= 90) or (code >= 97 and code <= 122) or
				(index > 0 and ((code >= 48 and code <= 57) or code == 95))):
			return false
	return true

func _validate(bytes: PackedByteArray) -> Array:
	if bytes.decode_u32(0) != 0x46546c67 or bytes.decode_u32(4) != 2 or bytes.decode_u32(8) != bytes.size():
		return []
	var size := bytes.decode_u32(12)
	var end := 20 + size
	if size < 2 or size > 128 * 1024 or size % 4 != 0 or end + 8 > bytes.size() or bytes.decode_u32(16) != 0x4e4f534a:
		return []
	var buf := bytes.slice(20, end)
	var source := buf.get_string_from_utf8()
	var parser := JSON.new()
	if source.to_utf8_buffer() != buf or parser.parse(source) != OK or not _only(parser.data, ROOT_FIELDS):
		return []
	var doc: Dictionary = parser.data
	if not _static._embedded(doc, 0):
		return []
	var raw_accessors: Variant = doc.get("accessors")
	if not raw_accessors is Array or raw_accessors.is_empty() or raw_accessors.size() > 128:
		return []
	for a: Variant in raw_accessors:
		if not _only(a, ["bufferView", "byteOffset", "componentType", "count", "type", "min", "max"]):
			return []
		var width: int = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}.get(a.get("type"), 0)
		if width == 0:
			return []
		for key: String in ["min", "max"]:
			if not a.has(key):
				continue
			if width == 16 or not a[key] is Array or a[key].size() != width:
				return []
			for value: Variant in a[key]:
				if not (value is int or value is float) or not is_finite(float(value)):
					return []
	var rig := _validate_rig(doc, raw_accessors)
	if rig.is_empty():
		return []
	var view_source: Variant = doc.get("bufferViews")
	if not view_source is Array or view_source.size() > 128:
		return []
	for view: Variant in view_source:
		if not _only(view, ["buffer", "byteOffset", "byteLength", "byteStride", "target"]):
			return []
	# The unchanged static validator validates a separately serialized, inert
	# projection for shared geometry, hierarchy, accessor and image checks.
	# MAT4 here describes the exact same tightly packed floats as four VEC4s.
	var matrix: Dictionary = raw_accessors[rig.binds]
	if not _int(matrix.get("bufferView"), 0, view_source.size() - 1) or view_source[int(matrix.bufferView)].has("byteStride"):
		return []
	var projection := doc.duplicate(true)
	projection.erase("skins")
	projection.erase("animations")
	projection.nodes[rig.mesh_node].erase("skin")
	projection.accessors[rig.binds].type = "VEC4"
	projection.accessors[rig.binds].count = int(matrix.count) * 4
	for primitive: Dictionary in projection.meshes[0].primitives:
		primitive.attributes.erase("JOINTS_0")
		primitive.attributes.erase("WEIGHTS_0")
	if not _static._validate_glb(_project_bytes(projection, bytes.slice(end))):
		return []
	var bin_start := end + 8
	var views := _static._make_views(view_source, int(doc.buffers[0].byteLength))
	var accessors := _static._make_accessors(projection.accessors, views, bytes, bin_start)
	if accessors.is_empty() or not _validate_binds(bytes, accessors[rig.binds]) or not _validate_weights(doc, bytes, raw_accessors, accessors, rig.joints.size(), rig.binds):
		return []
	return _validate_clips(doc.get("animations"), bytes, raw_accessors, accessors, rig.joints)

func _project_bytes(doc: Dictionary, bin: PackedByteArray) -> PackedByteArray:
	var json_bytes := JSON.stringify(doc).to_utf8_buffer()
	while json_bytes.size() % 4 != 0:
		json_bytes.append(32)
	var header := PackedByteArray()
	header.resize(20)
	header.encode_u32(0, 0x46546c67)
	header.encode_u32(4, 2)
	header.encode_u32(8, header.size() + json_bytes.size() + bin.size())
	header.encode_u32(12, json_bytes.size())
	header.encode_u32(16, 0x4e4f534a)
	return header + json_bytes + bin

func _validate_rig(doc: Dictionary, accessors: Array) -> Dictionary:
	var nodes: Variant = doc.get("nodes")
	var skins: Variant = doc.get("skins")
	var meshes: Variant = doc.get("meshes")
	var scenes: Variant = doc.get("scenes")
	if not nodes is Array or nodes.size() < 4 or nodes.size() > MAX_NODES or not skins is Array or skins.size() != 1:
		return {}
	if not meshes is Array or meshes.size() != 1 or not _only(meshes[0], ["name", "primitives"]) or not meshes[0].get("primitives") is Array or meshes[0].primitives.size() > 8:
		return {}
	if not scenes is Array or scenes.size() != 1 or not _only(scenes[0], ["name", "nodes"]):
		return {}
	var roots: Variant = scenes[0].get("nodes")
	if not roots is Array or roots.size() != 1 or not _int(roots[0], 0, 0):
		return {}
	var skin: Variant = skins[0]
	if not _only(skin, ["name", "skeleton", "joints", "inverseBindMatrices"]) or not _int(skin.get("skeleton"), 2, nodes.size() - 1):
		return {}
	var joints: Variant = skin.get("joints")
	var bind: Variant = skin.get("inverseBindMatrices")
	if not joints is Array or joints.size() != nodes.size() - 2 or joints.size() > MAX_JOINTS or not _int(bind, 0, accessors.size() - 1):
		return {}
	var m: Dictionary = accessors[int(bind)]
	if m.get("type") != "MAT4" or m.get("componentType") != 5126 or m.get("count") != joints.size():
		return {}
	var names := {}
	var node_parents := {}
	var joint_ids := {}
	for joint: Variant in joints:
		if not _int(joint, 2, nodes.size() - 1) or joint_ids.has(int(joint)):
			return {}
		joint_ids[int(joint)] = true
	for index in range(nodes.size()):
		var node: Variant = nodes[index]
		if not _only(node, ["name", "children", "mesh", "skin", "translation", "rotation", "scale"]) or not _name(node.get("name")) or names.has(node.name):
			return {}
		names[node.name] = true
		# Keep rest transforms stable under mobile skinning bounds. This profile
		# accepts only unit node scale; visual size belongs to the caller.
		if node.has("scale"):
			var scale: Variant = node.scale
			if not scale is Array or scale.size() != 3:
				return {}
			for axis: Variant in scale:
				if not _int(axis, 1, 1):
					return {}
		if index == 1:
			if not _int(node.get("mesh"), 0, 0) or not _int(node.get("skin"), 0, 0) or node.has("children"):
				return {}
		elif node.has("mesh") or node.has("skin"):
			return {}
		var children: Variant = node.get("children", [])
		if not children is Array or children.size() > MAX_JOINTS:
			return {}
		for child: Variant in children:
			if not _int(child, 1, nodes.size() - 1) or node_parents.has(int(child)) or index == int(child):
				return {}
			node_parents[int(child)] = index
	if node_parents.get(1) != 0 or node_parents.get(int(skin.skeleton)) != 0:
		return {}
	for joint: int in joint_ids:
		if joint == int(skin.skeleton):
			continue
		var cursor := joint
		var depth := 0
		while cursor != int(skin.skeleton) and depth < MAX_JOINTS:
			cursor = node_parents.get(cursor, -1)
			depth += 1
		if cursor != int(skin.skeleton):
			return {}
	for primitive: Variant in meshes[0].primitives:
		if not _only(primitive, ["attributes", "indices", "material", "mode"]) or not primitive.get("attributes") is Dictionary:
			return {}
		for attr: Variant in primitive.attributes.values():
			if not _int(attr, 0, accessors.size() - 1) or int(attr) == int(bind):
				return {}
	return {"mesh_node": 1, "joints": joint_ids, "binds": int(bind)}

func _validate_binds(bytes: PackedByteArray, mat: Dictionary) -> bool:
	for index in range(mat.count / 4):
		var at: int = mat.address + index * 64
		var x := Vector3(bytes.decode_float(at), bytes.decode_float(at + 4), bytes.decode_float(at + 8))
		var y := Vector3(bytes.decode_float(at + 16), bytes.decode_float(at + 20), bytes.decode_float(at + 24))
		var z := Vector3(bytes.decode_float(at + 32), bytes.decode_float(at + 36), bytes.decode_float(at + 40))
		var det := Basis(x, y, z).determinant()
		if not is_finite(det) or absf(det) < 0.001 or absf(det) > 1000.0:
			return false
		if bytes.decode_float(at + 12) != 0.0 or bytes.decode_float(at + 28) != 0.0 or bytes.decode_float(at + 44) != 0.0 or bytes.decode_float(at + 60) != 1.0:
			return false
	return true

func _validate_weights(doc: Dictionary, bytes: PackedByteArray, raw: Array, decoded: Array, joint_count: int, bind_id: int) -> bool:
	var total := 0
	for primitive: Dictionary in doc.meshes[0].primitives:
		var attributes: Dictionary = primitive.attributes
		var joint_id: Variant = attributes.get("JOINTS_0")
		var weight_id: Variant = attributes.get("WEIGHTS_0")
		if not _int(joint_id, 0, decoded.size() - 1) or not _int(weight_id, 0, decoded.size() - 1) or weight_id == bind_id:
			return false
		var joints: Dictionary = decoded[int(joint_id)]
		var weights: Dictionary = decoded[int(weight_id)]
		var pos: Dictionary = decoded[int(attributes.POSITION)]
		if raw[int(joint_id)].get("type") != "VEC4" or joints.comp not in [5121, 5123] or raw[int(weight_id)].get("type") != "VEC4" or weights.comp != 5126:
			return false
		if joints.count != pos.count or weights.count != pos.count:
			return false
		total += pos.count
		if total > MAX_VERTICES:
			return false
		for vertex in range(pos.count):
			var weight_sum := 0.0
			for axis in range(4):
				var pointer: int = joints.address + vertex * joints.stride + axis * (1 if joints.comp == 5121 else 2)
				var index := bytes.decode_u8(pointer) if joints.comp == 5121 else bytes.decode_u16(pointer)
				var weight := bytes.decode_float(weights.address + vertex * weights.stride + axis * 4)
				if index >= joint_count or weight < 0.0 or weight > 1.0:
					return false
				weight_sum += weight
			if absf(weight_sum - 1.0) > 0.001:
				return false
	return true

func _validate_clips(clips: Variant, bytes: PackedByteArray, raw: Array, decoded: Array, bones: Dictionary) -> Array:
	if not clips is Array or clips.is_empty() or clips.size() > MAX_CLIPS:
		return []
	var names := []
	for clip: Variant in clips:
		if not _only(clip, ["name", "channels", "samplers"]) or not _name(clip.get("name")) or clip.name in names:
			return []
		var channels: Variant = clip.get("channels")
		var samplers: Variant = clip.get("samplers")
		if not channels is Array or channels.is_empty() or channels.size() > MAX_JOINTS or not samplers is Array or samplers.size() != channels.size():
			return []
		var seen_samplers := {}
		var seen_bones := {}
		for channel: Variant in channels:
			if not _only(channel, ["sampler", "target"]) or not _int(channel.get("sampler"), 0, samplers.size() - 1) or seen_samplers.has(int(channel.sampler)):
				return []
			var target: Variant = channel.get("target")
			if not _only(target, ["node", "path"]) or not _int(target.get("node"), 2, MAX_NODES - 1) or not bones.has(int(target.node)) or seen_bones.has(int(target.node)) or target.get("path") != "rotation":
				return []
			var sampler: Variant = samplers[int(channel.sampler)]
			if not _only(sampler, ["input", "output", "interpolation"]) or sampler.get("interpolation", "LINEAR") not in ["LINEAR", "STEP"]:
				return []
			if not _int(sampler.get("input"), 0, decoded.size() - 1) or not _int(sampler.get("output"), 0, decoded.size() - 1):
				return []
			var times: Dictionary = decoded[int(sampler.input)]
			var values: Dictionary = decoded[int(sampler.output)]
			if times.comp != 5126 or raw[int(sampler.input)].get("type") != "SCALAR" or values.comp != 5126 or raw[int(sampler.output)].get("type") != "VEC4":
				return []
			if times.count < 2 or times.count > MAX_KEYS or values.count != times.count:
				return []
			var prev := -1.0
			for index in range(times.count):
				var stamp := bytes.decode_float(times.address + index * times.stride)
				if stamp < 0.0 or stamp <= prev or stamp > MAX_DURATION:
					return []
				prev = stamp
				var at: int = values.address + index * values.stride
				var q := Quaternion(bytes.decode_float(at), bytes.decode_float(at + 4), bytes.decode_float(at + 8), bytes.decode_float(at + 12))
				if absf(q.length_squared() - 1.0) > 0.01:
					return []
			seen_samplers[int(channel.sampler)] = true
			seen_bones[int(target.node)] = true
		names.append(clip.name)
	return names
