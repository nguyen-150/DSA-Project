class_name VisualizerHUD
extends CanvasLayer

var _label: RichTextLabel

func _ready():
	var panel := PanelContainer.new()
	panel.position = Vector2(12, 12)
	add_child(panel)
	_label = RichTextLabel.new()
	_label.bbcode_enabled = true
	_label.fit_content = true
	_label.scroll_active = false
	_label.custom_minimum_size = Vector2(340, 0)
	panel.add_child(_label)

func show_result(result: Dictionary, box_count: int):
	var hit = result["hit_id"]
	var hit_text := "MISS (no box hit)"
	if hit != null and result["t"] != null:
		hit_text = "%s   t = %.3f" % [hit, float(result["t"])]
	var match_text := "[color=red]FALSE[/color]"
	if result.get("oracle_match", false):
		match_text = "[color=lime]TRUE[/color]"
	var s := ""
	s += "[b]Hit:[/b] %s\n" % hit_text
	s += "[b]BVH:[/b] %d nodes, %d leaf boxes tested, %d boxes culled\n" % [
		int(result["tested_nodes"]), int(result["tested_primitives"]), int(result["culled_boxes"])]
	s += "[b]Brute-Force:[/b] %d boxes (computed here = scene box count)\n" % box_count
	s += "[b]Query time (Java):[/b] %.6f ms\n" % float(result["query_time_ms"])
	s += "[b]Oracle Match:[/b] %s\n\n" % match_text
	s += "[color=lime]Green[/color]: hit box\n"
	s += "[color=orange]Orange[/color]: tested, missed\n"
	s += "[color=gray]Gray[/color]: culled by BVH"
	_label.text = s
	s += "\n\n[T] 2D top view    [Esc] back to 3D"
