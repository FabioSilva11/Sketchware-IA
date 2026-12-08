extends RefCounted
## The current editor document may be staged beside v1-v3; migration never overwrites a legacy scene.

const Graph = preload("scene_graph.gd")
const Legacy = preload("scene_model.gd")

func load_into(graph: RefCounted, current: String, legacy: String = "") -> String:
	if not graph is Graph or current.is_empty():
		return "invalid"
	if FileAccess.file_exists(current):
		var raw: Variant = _read_bounded(current)
		return "current" if raw is String and graph.from_json(raw) else "invalid"
	if legacy.is_empty() or current == legacy or not FileAccess.file_exists(legacy):
		return "missing"
	if _read_bounded(legacy) == null:
		return "invalid"
	var previous := Legacy.new()
	return "legacy" if previous.load_scene(legacy) and graph.from_legacy(previous) else "invalid"

func save_graph(graph: RefCounted, target: String) -> bool:
	if not graph is Graph or target.is_empty():
		return false
	var json: String = graph.to_json()
	if json.to_utf8_buffer().size() > Graph.MAX_JSON_BYTES:
		return false
	var suffix := ".%s.%s.tmp" % [Time.get_ticks_usec(), randi()]
	var temporary := target + suffix
	var file := FileAccess.open(temporary, FileAccess.WRITE)
	if file == null:
		return false
	file.store_string(json)
	file.flush()
	var result := file.get_error()
	file.close()
	if result == OK:
		result = DirAccess.rename_absolute(temporary, target)
	if result != OK:
		DirAccess.remove_absolute(temporary)
	return result == OK

func _read_bounded(path: String) -> Variant:
	var file := FileAccess.open(path, FileAccess.READ)
	if file == null:
		return null
	var length := file.get_length()
	if length < 2 or length > Graph.MAX_JSON_BYTES:
		file.close()
		return null
	var bytes := file.get_buffer(length)
	file.close()
	if bytes.size() != length:
		return null
	var json := bytes.get_string_from_utf8()
	# Invalid UTF-8 cannot round-trip unchanged.
	return json if json.to_utf8_buffer() == bytes else null
