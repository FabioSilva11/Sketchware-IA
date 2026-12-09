extends SceneTree
const Graph = preload("res://game3d/scene_graph.gd")
func _initialize() -> void:
	call_deferred("_run")
func _run() -> void:
	var graph := Graph.new()
	var first := graph.add_object("hud_text")
	if first <= 0:
		return _fail("The scene must accept a manually placed Texto HUD.")
	if graph.add_object("hud_text") <= first:
		return _fail("Two independent Texto HUD widgets must be supported.")
	var settings := {"text":"Saída","color":"#33CCFF","x":120,"y":160,"width":460,"height":180}
	if not graph.update_object(first, {"hud_text": settings}):
		return _fail("Screen layout and text must support explicit edits.")
	var reloaded := Graph.new()
	if not reloaded.from_json(graph.to_json()) or reloaded.get_object(first).get("hud_text") != settings:
		return _fail("Texto HUD settings must survive scene serialization unchanged.")
	var original := graph.snapshot()
	var offscreen := settings.duplicate()
	offscreen.x = 900
	if graph.update_object(first, {"hud_text": offscreen}) or graph.snapshot() != original:
		return _fail("A partly offscreen rectangle must be rejected without mutation.")
	var group := graph.add_object("group")
	if graph.reparent(first, group):
		return _fail("A screen widget cannot be parented under a world object.")
	print("PASS: distinct screen HUD, editable layout, persistence and invalid layout rollback.")
	quit(0)
func _fail(message: String) -> void:
	printerr(message)
	quit(1)
