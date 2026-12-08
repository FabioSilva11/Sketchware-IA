extends Node
## Opens the defined initial scene, never a previous editor selection.
## Standalone games do not inherit the editor's scene picker.
const BUNDLED_COLLECTION := "res://scene-collection-v1.json"

@onready var runner = $SceneRunner

func _ready() -> void:
	if runner.open_bundle(BUNDLED_COLLECTION):
		return
	push_error("O pacote de cenas 3D não pôde ser aberto.")
	var overlay := CanvasLayer.new()
	add_child(overlay)
	var center := CenterContainer.new()
	overlay.add_child(center)
	center.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	var message := Label.new()
	message.text = "Não foi possível abrir as cenas do jogo."
	center.add_child(message)
