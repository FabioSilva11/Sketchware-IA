extends Node3D
## Standalone entry point for a graph exported by the 3D editor.
const Graph = preload("scene_graph.gd")
const Storage = preload("editor_scene_storage.gd")
const Runtime = preload("scene_playtest.gd")
const BUNDLED := "res://scene3d.json"
var game: Node3D

func _ready() -> void:
	var graph := Graph.new()
	var storage := Storage.new()
	if storage.load_into(graph, BUNDLED) != "current":
		_problem("Não foi possível abrir a cena 3D exportada.")
		return
	var candidate := Runtime.new()
	if not candidate.configure(graph.snapshot()):
		candidate.free()
		_problem("A cena 3D não pôde ser executada.")
		return
	game = candidate
	add_child(game)

func _problem(message: String) -> void:
	var hud := CanvasLayer.new()
	add_child(hud)
	var label := Label.new()
	label.position = Vector2(12, 16)
	label.text = message
	hud.add_child(label)
