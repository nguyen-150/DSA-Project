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
	_label.custom_minimum_size = Vector2(380, 0)
	_label.add_theme_font_size_override("normal_font_size", 17)
	_label.add_theme_font_size_override("bold_font_size", 17)
	panel.add_child(_label)

func show_result(result: Dictionary, box_count: int):
	var is_lidar: bool = result.has("rays")
	var hit = result["hit_id"]
	var hit_text := "MISS (no box hit)"
	if hit != null and result["t"] != null:
		hit_text = "%s   t = %.3f" % [hit, float(result["t"])]
	var match_text := "[color=red]FALSE[/color]"
	if result.get("oracle_match", false):
		match_text = "[color=lime]TRUE[/color]"
	var s := ""
	if is_lidar:
		var total_rays := int(result["total_rays"])
		var tested := int(result["total_tested_primitives"])
		s += "[b]Lidar:[/b] %d rays\n" % total_rays
		s += "[b]Nearest hit:[/b] %s\n" % hit_text
		s += "[b]Min front distance:[/b] %.2f\n" % float(result["min_front_distance"])
		s += "[b]Chosen heading:[/b] %.1f deg\n" % float(result["chosen_heading_deg"])
		s += "[b]BVH:[/b] %d box tests, %d boxes never tested\n" % [tested, int(result["total_culled"])]
		s += "[b]Brute-Force would test:[/b] %d box tests (%d boxes x %d rays)\n" % [
			box_count * total_rays, box_count, total_rays]
		s += "[b]Oracle Match (all rays):[/b] %s\n\n" % match_text
		s += "[color=red]Red[/color] to [color=lime]green[/color] beams: near to far\n"
		s += "[color=orangered]Orange-red[/color]: moving obstacle\n"
	else:
		s += "[b]Hit:[/b] %s\n" % hit_text
		s += "[b]BVH:[/b] %d nodes, %d leaf boxes tested, %d boxes culled\n" % [
			int(result["tested_nodes"]), int(result["tested_primitives"]), int(result["culled_boxes"])]
		s += "[b]Brute-Force:[/b] %d boxes (computed here = scene box count)\n" % box_count
		s += "[b]Query time (Java):[/b] %.6f ms\n" % float(result["query_time_ms"])
		s += "[b]Oracle Match:[/b] %s\n\n" % match_text
	s += "[color=lime]Green[/color]: hit box\n"
	s += "[color=orange]Orange[/color]: tested, missed\n"
	s += "[color=gray]Gray[/color]: culled by BVH"
	s += "\n\n[T] 2D top view    [Esc] back to 3D"
	s += "\n[Space] play/pause    [Left/Right] step"
	_label.text = s
