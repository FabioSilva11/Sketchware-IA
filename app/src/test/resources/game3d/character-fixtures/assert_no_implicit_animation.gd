extends SceneTree
func _initialize() -> void:
	call_deferred("_run")

func _run() -> void:
	var host: Node = load(ProjectSettings.get_setting("application/run/main_scene")).instantiate()
	root.add_child(host)
	await process_frame
	var runtime = host.get_node("SceneRunner").runtime
	var visual: Node = runtime.actor.player.get_node("CharacterVisual")
	var player := visual.find_children("*", "AnimationPlayer", true, false)[0] as AnimationPlayer
	if player.is_playing():
		push_error("Aparência iniciou um clipe sem bloco no evento.")
		quit(1)
		return
	quit(0)
