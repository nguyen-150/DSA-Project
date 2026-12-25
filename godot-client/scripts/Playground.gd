extends Node3D

const BOX := Color("3d8bff")
const HIT := Color("2dffa0")
const CROSSED := Color("ffb020")
const DIMMED := Color("5a6b8c")
const RAY := Color("ffe066")
const SELECTED := Color("ffffff")
const PRUNE := Color("ff4d6d")
const BEST := Color("22e6ff")
const BG := Color("0a1022")
const PANEL := Color("121a33")
const LEFT_HALF := Color("ff7ad9")
const RIGHT_HALF := Color("ffb020")
const BuildTree := preload("res://scripts/BuildTree.gd")

var proc: Dictionary
var pipe: FileAccess
var err_pipe: FileAccess
var buf := PackedByteArray()
var scene_data: Dictionary = {}
var steps: Array = []
var step_i := -1
var building := false # true while showing how the BVH is built
var right_panel: PanelContainer
var trace_legend: RichTextLabel
var setup_box: VBoxContainer
var tree_panel: PanelContainer
var tree_scroll: ScrollContainer
var tree: Control
var sel_ray := ""
var dim := 3
var world: Node3D
var floor_grid: MeshInstance3D
var cam3d: OrbitCamera
var cam2d: Camera3D
var ray_list: ItemList
var box_list: ItemList
var info: RichTextLabel
var box_count: Label
var ray_count: Label
var dim_button: Button
var in_boxes: SpinBox
var in_rays: SpinBox
var in_seed: SpinBox
var timer: Timer

func _ready():
	_build_stage()
	_build_ui()
	_start_java()

func _build_stage():
	var env := Environment.new()
	env.background_mode = Environment.BG_COLOR
	env.background_color = BG
	env.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	env.ambient_light_color = Color("8fa8ff")
	env.ambient_light_energy = 0.5
	env.glow_enabled = true
	env.glow_intensity = 0.7
	env.glow_bloom = 0.05
	var we := WorldEnvironment.new()
	we.environment = env
	add_child(we)
	var sun := DirectionalLight3D.new()
	sun.rotation_degrees = Vector3(-50, 35, 0)
	add_child(sun)

	cam3d = OrbitCamera.new()
	add_child(cam3d)
	cam3d.focus(Vector3.ZERO, 34.0, 32.0)
	cam2d = Camera3D.new()
	cam2d.projection = Camera3D.PROJECTION_ORTHOGONAL
	cam2d.rotation_degrees = Vector3(-90, 0, 0)
	cam2d.position = Vector3(0, 100, 0)
	cam2d.size = 32.0
	add_child(cam2d)
	cam3d.make_current()

	var im := ImmediateMesh.new()
	im.surface_begin(Mesh.PRIMITIVE_LINES)
	for i in range(-14, 15, 2):
		for p in [Vector3(i, 0, -14), Vector3(i, 0, 14), Vector3(-14, 0, i), Vector3(14, 0, i)]:
			im.surface_add_vertex(p)
	im.surface_end()
	floor_grid = MeshInstance3D.new()
	floor_grid.mesh = im
	floor_grid.material_override = _mat(Color(0.3, 0.45, 0.8, 0.18), 0.5)
	floor_grid.position.y = -6.5
	add_child(floor_grid)

	world = Node3D.new()
	add_child(world)

# ---------- Java ----------
func _start_java():
	var cp := ProjectSettings.globalize_path("res://../java-core/out")
	proc = OS.execute_with_pipe("java", ["-cp", cp, "DemoServer"], false)
	if proc.is_empty():
		info.text = "Cannot run java"
		return
	pipe = proc["stdio"]
	err_pipe = proc["stderr"]
	_send("SCENE")

func _send(cmd: String):
	if pipe:
		pipe.store_line(cmd)
		pipe.flush()

func _process(_delta):
	if pipe == null:
		return
	# Drain stderr so Java never blocks on a full pipe
	var e: int = err_pipe.get_length()
	if e > 0:
		printerr(err_pipe.get_buffer(e).get_string_from_utf8())
	var n: int = pipe.get_length()
	if n > 0:
		buf.append_array(pipe.get_buffer(n))
	var end := buf.find(10)
	while end >= 0:
		_on_line(buf.slice(0, end).get_string_from_utf8().strip_edges())
		buf = buf.slice(end + 1)
		end = buf.find(10)

func _exit_tree():
	_send("QUIT")
	if not proc.is_empty():
		OS.kill(proc["pid"])

func _on_line(line: String):
	var data = JSON.parse_string(line)
	if not data is Dictionary:
		return
	if data["type"] == "scene":
		scene_data = data
		dim = int(data["dim"])
		_leave_build()
		steps = []
		step_i = -1
		timer.stop()
		_apply_view()
		_fill_lists()
		_draw()
		info.text = "Select a ray to see each step."
		if sel_ray != "":
			_send("TRACE " + sel_ray) # keep the selection after any change
	elif data["type"] == "build":
		building = true
		sel_ray = ""
		ray_list.deselect_all()
		box_list.deselect_all()
		timer.stop()
		steps = data["steps"]
		step_i = -1
		trace_legend.clear()
		trace_legend.append_text("[color=#%s]■[/color] Left half   [color=#%s]■[/color] Right half   [color=#%s]■[/color] Leaf\n" % [
			LEFT_HALF.to_html(false), RIGHT_HALF.to_html(false), HIT.to_html(false)])
		_set_build_layout(true)
		tree.set_tree(steps)
		if steps.size() > 0:
			_go(0)
	elif data["type"] == "trace":
		steps = data["steps"]
		step_i = -1
		_draw()
		info.text = "[b]%s[/b]\n%d steps. Press Next step." % [sel_ray, steps.size()]
	elif data["type"] == "bench":
		_show_bench(data["rows"])
	else:
		info.text = "Error from Java: %s" % data["msg"]

# ---------- UI ----------
func _style(color: Color, pad := 8) -> StyleBoxFlat:
	var s := StyleBoxFlat.new()
	s.bg_color = color
	s.set_corner_radius_all(8)
	s.set_content_margin_all(pad)
	return s

func _theme() -> Theme:
	var t := Theme.new()
	t.default_font_size = 15
	t.set_stylebox("panel", "PanelContainer", _style(Color(PANEL, 0.94), 12))
	t.set_stylebox("normal", "Button", _style(Color("223061"), 7))
	t.set_stylebox("hover", "Button", _style(Color("31458a"), 7))
	t.set_stylebox("pressed", "Button", _style(Color("3d8bff"), 7))
	t.set_stylebox("focus", "Button", StyleBoxEmpty.new())
	t.set_stylebox("panel", "ItemList", _style(Color("0c1328"), 6))
	t.set_stylebox("selected", "ItemList", _style(Color("31458a"), 2))
	t.set_stylebox("selected_focus", "ItemList", _style(Color("31458a"), 2))
	t.set_stylebox("normal", "LineEdit", _style(Color("0c1328"), 6))
	return t

func _panel(layer: CanvasLayer, left: bool) -> VBoxContainer:
	var panel := PanelContainer.new()
	panel.theme = _theme()
	layer.add_child(panel)
	panel.anchor_bottom = 1.0
	panel.offset_top = 10.0
	panel.offset_bottom = -10.0
	if left:
		panel.offset_left = 10.0
		panel.offset_right = 270.0
	else:
		panel.anchor_left = 1.0
		panel.anchor_right = 1.0
		panel.offset_left = -310.0
		panel.offset_right = -10.0
	var box := VBoxContainer.new()
	box.add_theme_constant_override("separation", 8)
	panel.add_child(box)
	return box

func _button(parent: Node, text: String, action: Callable) -> Button:
	var b := Button.new()
	b.text = text
	b.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	b.pressed.connect(action)
	parent.add_child(b)
	return b

func _row(parent: Node) -> HBoxContainer:
	var r := HBoxContainer.new()
	parent.add_child(r)
	return r

func _counter(parent: Node, caption: String, color: Color) -> Label:
	var card := PanelContainer.new()
	card.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	card.add_theme_stylebox_override("panel", _style(Color("0c1328")))
	parent.add_child(card)
	var v := VBoxContainer.new()
	card.add_child(v)
	var number := Label.new()
	number.text = "0"
	number.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	number.add_theme_font_size_override("font_size", 32)
	number.add_theme_color_override("font_color", color)
	v.add_child(number)
	var label := Label.new()
	label.text = caption
	label.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	v.add_child(label)
	return number

func _spin(parent: Node, label: String, value: int, max_value: int) -> SpinBox:
	var s := SpinBox.new()
	s.prefix = label
	s.max_value = max_value
	s.value = value
	parent.add_child(s)
	return s

func _list(parent: Node) -> ItemList:
	var l := ItemList.new()
	l.size_flags_vertical = Control.SIZE_EXPAND_FILL
	parent.add_child(l)
	return l

func _build_ui():
	var layer := CanvasLayer.new()
	add_child(layer)
	var left := _panel(layer, true)
	var counters := _row(left)
	box_count = _counter(counters, "Boxes", BOX)
	ray_count = _counter(counters, "Rays", RAY)
	var views := _row(left)
	dim_button = _button(views, "View in 2D", func(): _send("DIM %d" % (5 - dim)))
	_button(views, "Benchmark", _run_bench)
	var ray_buttons := _row(left)
	_button(ray_buttons, "Add ray", func(): _send("ADD_RAY"))
	_button(ray_buttons, "Delete ray", func(): _delete(ray_list, "DEL_RAY"))
	ray_list = _list(left)
	ray_list.allow_reselect = true
	ray_list.item_selected.connect(_on_ray_selected)
	_button(left, "Show all rays", _clear_selection)
	var box_buttons := _row(left)
	_button(box_buttons, "Add box", func(): _send("ADD_BOX"))
	_button(box_buttons, "Delete box", func(): _delete(box_list, "DEL_BOX"))
	box_list = _list(left)
	box_list.item_selected.connect(func(_i): _draw())

	var right := _panel(layer, false)
	right_panel = right.get_parent()
	var nav := _row(right)
	_button(nav, "Previous", func(): _go(step_i - 1))
	_button(nav, "Play / Pause", _toggle_play)
	_button(nav, "Next step", func(): _go(step_i + 1))
	info = RichTextLabel.new()
	info.bbcode_enabled = true
	info.selection_enabled = true # formulas can be copied
	info.size_flags_vertical = Control.SIZE_EXPAND_FILL
	right.add_child(info)
	var legend := RichTextLabel.new()
	legend.bbcode_enabled = true
	legend.fit_content = true
	trace_legend = legend
	_trace_legend()
	right.add_child(legend)
	_button(right, "Show BVH build", func(): _send("BUILD"))
	setup_box = VBoxContainer.new()
	setup_box.add_theme_constant_override("separation", 8)
	right.add_child(setup_box)
	setup_box.add_child(HSeparator.new())
	in_boxes = _spin(setup_box, "Boxes: ", 15, 100000)
	in_rays = _spin(setup_box, "Rays: ", 8, 2000)
	in_seed = _spin(setup_box, "Seed: ", 1, 9999)
	_button(setup_box, "Create scene", _init_scene)

	# tree diagram, between the two side panels
	tree_panel = PanelContainer.new()
	tree_panel.theme = _theme()
	tree_panel.anchor_top = 0.52
	tree_panel.anchor_bottom = 1.0
	tree_panel.anchor_right = 1.0
	tree_panel.offset_left = 280.0
	tree_panel.offset_right = -490.0
	tree_panel.offset_bottom = -10.0
	tree_panel.visible = false
	layer.add_child(tree_panel)
	tree_scroll = ScrollContainer.new()
	tree_panel.add_child(tree_scroll)
	tree = BuildTree.new()
	tree.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	tree.node_clicked.connect(_go)
	tree_scroll.add_child(tree)

	timer = Timer.new()
	timer.wait_time = 0.7
	timer.timeout.connect(func(): _go(step_i + 1))
	add_child(timer)

func _trace_legend():
	trace_legend.clear()
	for item in [[HIT, "First hit"], [CROSSED, "Also crossed by the ray"], [DIMMED, "Not crossed"], [PRUNE, "Skipped branch"], [BEST, "Best distance so far"]]:
		trace_legend.append_text("[color=#%s]■[/color] %s\n" % [item[0].to_html(false), item[1]])

func _leave_build():
	if not building:
		return
	building = false
	steps = []
	step_i = -1
	timer.stop()
	_set_build_layout(false)
	_trace_legend()

# Wider formula panel; setup controls are hidden and the view shifts left so boxes stay visible
func _set_build_layout(on: bool):
	right_panel.offset_left = -480.0 if on else -310.0
	setup_box.visible = not on
	tree_panel.visible = on
	cam3d.v_offset = -11.0 if on else 0.0 # move the boxes up, above the tree
	cam2d.v_offset = -11.0 if on else 0.0
	cam2d.size = 46.0 if on else 32.0
	cam3d.h_offset = 8.5 if on else 0.0
	cam2d.h_offset = 5.5 if on else 0.0

# Only changes the camera and floor; the data stays in Java
func _apply_view():
	if dim == 2:
		cam2d.make_current()
	else:
		cam3d.make_current()
	cam3d.set_process_unhandled_input(dim == 3)
	floor_grid.position.y = -6.5 if dim == 3 else -0.6
	dim_button.text = "View in 2D" if dim == 3 else "View in 3D"

func _init_scene():
	sel_ray = ""
	_send("INIT %d %d %d %d" % [int(in_boxes.value), int(in_rays.value), int(in_seed.value), dim])

func _run_bench():
	_leave_build()
	_draw()
	info.text = "Measuring..."
	_send("BENCH %d %d" % [int(in_boxes.value), int(in_rays.value)])

func _delete(list: ItemList, cmd: String):
	var picked := list.get_selected_items()
	if picked.is_empty():
		return
	var id: String = list.get_item_metadata(picked[0])
	if id == sel_ray:
		sel_ray = ""
	_send("%s %s" % [cmd, id])

func _clear_selection():
	_leave_build()
	sel_ray = ""
	steps = []
	step_i = -1
	timer.stop()
	ray_list.deselect_all()
	box_list.deselect_all()
	info.text = "Select a ray to see each step."
	_draw()

func _fill_lists():
	ray_list.clear()
	box_list.clear()
	for r in scene_data["rays"]:
		var i := ray_list.add_item("%s -> %s" % [r["id"], r["first"]])
		ray_list.set_item_metadata(i, r["id"])
		if r["id"] == sel_ray:
			ray_list.select(i)
	for b in scene_data["boxes"]:
		var i := box_list.add_item(b["id"])
		box_list.set_item_metadata(i, b["id"])
	box_count.text = str(scene_data["boxes"].size())
	ray_count.text = str(scene_data["rays"].size())

func _on_ray_selected(i: int):
	_leave_build()
	sel_ray = ray_list.get_item_metadata(i)
	timer.stop()
	_send("TRACE " + sel_ray)

func _toggle_play():
	if timer.is_stopped():
		timer.start()
	else:
		timer.stop()

func _go(i: int):
	if steps.is_empty():
		return
	step_i = clampi(i, 0, steps.size() - 1)
	if step_i == steps.size() - 1:
		timer.stop()
	if building:
		info.text = "[b]Build step %d / %d[/b]\n\n%s" % [step_i + 1, steps.size(), steps[step_i]["text"]]
		info.scroll_to_line(0)
		_draw()
		tree.show_step(step_i)
		_follow_tree()
		return
	var s: Dictionary = steps[step_i]
	var verdict := "miss or farther than limit"
	if s["kind"] == "prune":
		verdict = "skip the whole branch"
	elif s["t"] != null:
		verdict = "hit, t = %.2f" % float(s["t"])
	info.text = "[b]Step %d / %d[/b]\n\n%s %s\n\n%s\n\nResult: %s\nBest: %s\n\nBoxes tested\nBVH: %d\nBrute force: %d" % [
		step_i + 1, steps.size(), s["kind"], s["id"],
		str(s["calc"]).replace(" | ", "\n"),
		verdict, s["best"], int(s["tests"]), scene_data["boxes"].size()]
	_draw()

# Keep the current tree node in view (waits one frame for the panel to get its size)
func _follow_tree():
	await get_tree().process_frame
	if not building or step_i < 0:
		return
	var p: Vector2 = tree.current_position()
	tree_scroll.scroll_horizontal = int(p.x - tree_scroll.size.x * 0.5)
	tree_scroll.scroll_vertical = int(p.y - tree_scroll.size.y * 0.5)

func _show_bench(rows: Array):
	var text := "[b]Benchmark[/b] (total ms for all rays)\n"
	for r in rows:
		text += "\n[b]N = %d, R = %d[/b]\nBrute: %.3f ms\nBVH: %.3f ms (%.1fx faster)\nTree build: %.2f ms\nTree nodes: %d\nBoxes tested per ray: %.1f\nMismatches: %d\n" % [
			int(r["n"]), int(r["r"]), r["brute"], r["bvh"],
			r["brute"] / maxf(r["bvh"], 0.000001),
			r["build"], int(r["nodes"]), r["tests"], int(r["wrong"])]
	info.text = text

# ---------- drawing ----------
func _mat(color: Color, glow := 0.0) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.albedo_color = color
	m.roughness = 0.25
	m.metallic = 0.2
	if glow > 0.0:
		m.emission_enabled = true
		m.emission = Color(color, 1.0)
		m.emission_energy_multiplier = glow
	if color.a < 1.0:
		m.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	return m

func _mesh(mesh: Mesh, pos: Vector3, mat: Material) -> MeshInstance3D:
	var node := MeshInstance3D.new()
	node.mesh = mesh
	node.material_override = mat
	node.position = pos
	world.add_child(node)
	return node

# A glowing rod between two points (thicker and clearer than a 1 px line)
func _tube(a: Vector3, b: Vector3, radius: float, color: Color, glow := 1.2):
	if a.distance_to(b) < 0.001:
		return
	var mesh := CylinderMesh.new()
	mesh.top_radius = radius
	mesh.bottom_radius = radius
	mesh.height = a.distance_to(b)
	mesh.radial_segments = 6
	var node := _mesh(mesh, (a + b) * 0.5, _mat(color, glow))
	node.quaternion = Quaternion(Vector3.UP, (b - a).normalized())

# The 12 edges of a box
func _edges(a: Vector3, b: Vector3, radius: float, color: Color, glow: float):
	for i in 8:
		for bit in [1, 2, 4]:
			if i & bit == 0:
				var pts: Array = []
				for j in [i, i | bit]:
					pts.append(Vector3(b.x if j & 1 else a.x, b.y if j & 2 else a.y, b.z if j & 4 else a.z))
				_tube(pts[0], pts[1], radius, color, glow)

func _solid_box(lo: Vector3, hi: Vector3, color: Color, alpha: float, edge: float, glow: float):
	var mesh := BoxMesh.new()
	mesh.size = hi - lo
	_mesh(mesh, (lo + hi) * 0.5, _mat(Color(color, alpha), 0.15))
	_edges(lo, hi, edge, color, glow)

func _draw_build():
	var s: Dictionary = steps[step_i]
	var leaf := int(s["axis"]) < 0
	for b in scene_data["boxes"]:
		var lo := DataLoader.to_vec3(b["min"])
		var hi := DataLoader.to_vec3(b["max"])
		var id: String = b["id"]
		if not id in s["boxes"]:
			_solid_box(lo, hi, DIMMED, 0.06, 0.01, 0.1)
			continue
		var color := HIT
		if not leaf:
			color = LEFT_HALF if id in s["left"] else RIGHT_HALF
		_solid_box(lo, hi, color, 0.45, 0.035, 1.0)
		var tag := Label3D.new()
		tag.text = id.replace("box_", "")
		tag.billboard = BaseMaterial3D.BILLBOARD_ENABLED
		tag.no_depth_test = true
		tag.font_size = 56
		tag.outline_size = 16
		tag.position = (lo + hi) * 0.5
		world.add_child(tag)
	var a := DataLoader.to_vec3(s["min"])
	var z := DataLoader.to_vec3(s["max"])
	_edges(a, z, 0.07, SELECTED, 1.5)
	if not leaf: # flat slab showing where the node is cut
		var axis := int(s["axis"])
		var lo := a
		var hi := z
		lo[axis] = float(s["split"]) - 0.02
		hi[axis] = float(s["split"]) + 0.02
		_solid_box(lo, hi, RAY, 0.18, 0.02, 0.8)

func _draw():
	for c in world.get_children():
		world.remove_child(c)
		c.queue_free()
	if scene_data.is_empty():
		return
	if building:
		if step_i >= 0:
			_draw_build()
		return
	var chosen: Dictionary = {}
	for r in scene_data["rays"]:
		if r["id"] == sel_ray:
			chosen = r
	var hit_ids: Array = []
	if not chosen.is_empty():
		for h in chosen["hits"]:
			hit_ids.append(h["id"])
	var picked_box := ""
	var picked := box_list.get_selected_items()
	if not picked.is_empty():
		picked_box = box_list.get_item_metadata(picked[0])

	for b in scene_data["boxes"]:
		var lo := DataLoader.to_vec3(b["min"])
		var hi := DataLoader.to_vec3(b["max"])
		if chosen.is_empty():
			# slight hue shift by position so neighbouring boxes are easy to tell apart
			var c := BOX
			c.h = fposmod(BOX.h + (lo.x + lo.z) * 0.006, 1.0)
			_solid_box(lo, hi, c, 0.38, 0.025, 0.9)
		elif b["id"] == chosen["first"]:
			_solid_box(lo, hi, HIT, 0.7, 0.06, 2.2)
		elif b["id"] in hit_ids:
			_solid_box(lo, hi, CROSSED, 0.4, 0.035, 1.2)
		else:
			_solid_box(lo, hi, DIMMED, 0.1, 0.012, 0.2)
		if b["id"] == picked_box:
			_edges(lo - Vector3.ONE * 0.15, hi + Vector3.ONE * 0.15, 0.04, SELECTED, 2.0)
		if b["id"] == picked_box or (not chosen.is_empty() and b["id"] == chosen["first"]):
			var tag := Label3D.new()
			tag.text = b["id"]
			tag.billboard = BaseMaterial3D.BILLBOARD_ENABLED
			tag.no_depth_test = true
			tag.font_size = 64
			tag.outline_size = 16
			tag.position = Vector3((lo.x + hi.x) * 0.5, hi.y + 0.8, (lo.z + hi.z) * 0.5)
			world.add_child(tag)

	for r in scene_data["rays"]:
		var o := DataLoader.to_vec3(r["o"])
		var d := DataLoader.to_vec3(r["d"])
		var color := Color(RAY, 0.75)
		var radius := 0.03
		if not chosen.is_empty():
			var mine: bool = r["id"] == sel_ray
			color = SELECTED if mine else Color(RAY, 0.08)
			radius = 0.06 if mine else 0.015
		_tube(o, o + d * 40.0, radius, color, 1.2 if color.a > 0.5 else 0.0)
		var start := SphereMesh.new()
		start.radius = radius * 4.0
		start.height = radius * 8.0
		_mesh(start, o, _mat(color, 1.0))

	if chosen.is_empty():
		return
	var origin := DataLoader.to_vec3(chosen["o"])
	var dir := DataLoader.to_vec3(chosen["d"])
	for h in chosen["hits"]:
		var dot := SphereMesh.new()
		dot.radius = 0.2
		dot.height = 0.4
		var c := HIT if h["id"] == chosen["first"] else CROSSED
		_mesh(dot, origin + dir * float(h["t"]), _mat(c, 2.5))
	if step_i >= 0:
		var s: Dictionary = steps[step_i]
		var c := PRUNE if s["kind"] == "prune" else CROSSED
		_edges(DataLoader.to_vec3(s["min"]), DataLoader.to_vec3(s["max"]), 0.07, c, 2.5)
		if s["best_t"] != null:
			_tube(origin, origin + dir * float(s["best_t"]), 0.1, BEST, 2.0)
