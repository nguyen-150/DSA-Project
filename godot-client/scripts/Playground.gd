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
const PICK_PIXELS := 8.0   # how close the mouse must be to a ray to pick it
const ZOOM_STEP := 1.15
const SIZE_2D := 32.0      # default 2D view height, in world units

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
var axes_root: Node3D
var slab_button: Button
var slab_label: RichTextLabel
var zoom_row: HBoxContainer
var brute := false # true while stepping through brute force
var strategy := "MEDIAN"
var tree_button: Button
var tree_label: Label
var cases_button: Button

func _ready():
	_build_stage()
	_build_axes()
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
	cam2d.size = SIZE_2D
	add_child(cam2d)
	cam3d.make_current()
	cam3d.set_process_unhandled_input(false) # the mouse is handled in this script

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
		_show_trees(data)
		info.text = data.get("note", "Select a ray to see each step.")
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
		if data["ray"] != sel_ray:
			return # something else was picked while Java was answering
		brute = data["brute"]
		steps = data["steps"]
		step_i = -1
		timer.stop()
		_draw()
		info.text = "[b]%s, %s[/b]\n%d steps. Press Next step." % [sel_ray, "brute force" if brute else "BVH", steps.size()]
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
	zoom_row = _row(left)
	_button(zoom_row, "Zoom in", func(): _zoom_2d(1.0 / ZOOM_STEP, _screen_center()))
	_button(zoom_row, "Zoom out", func(): _zoom_2d(ZOOM_STEP, _screen_center()))
	_button(zoom_row, "Reset", _reset_2d)
	zoom_row.visible = false
	var hint := Label.new()
	hint.text = "Left click: pick ray / box\nRight drag: change view\nWheel: zoom"
	hint.add_theme_font_size_override("font_size", 13)
	hint.add_theme_color_override("font_color", Color("8fa8ff"))
	hint.position = Vector2(280, 10) # just right of the left panel
	layer.add_child(hint)
	var axes_button := _button(left, "Hide axes", func(): pass)
	axes_button.pressed.connect(func():
		axes_root.visible = not axes_root.visible
		axes_button.text = "Hide axes" if axes_root.visible else "Show axes")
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
	box_list.item_selected.connect(_on_box_selected)
	
	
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
	slab_label = RichTextLabel.new()
	slab_label.bbcode_enabled = true
	slab_label.size_flags_vertical = Control.SIZE_EXPAND_FILL
	slab_label.selection_enabled = true
	slab_label.visible = false
	right.add_child(slab_label)
	var trace_row := _row(right)
	slab_button = _button(trace_row, "Show slab", func(): pass)
	slab_button.toggle_mode = true
	slab_button.toggled.connect(func(on):
		slab_button.text = "Hide slab" if on else "Show slab"
		_draw())
	_button(trace_row, "Brute force", _brute_steps)
	var legend := RichTextLabel.new()
	legend.bbcode_enabled = true
	legend.fit_content = true
	trace_legend = legend
	_trace_legend()
	right.add_child(legend)
	var tree_row := _row(right)
	_button(tree_row, "Show BVH build", func(): _send("BUILD"))
	tree_button = _button(tree_row, "Use SAH", func(): _send("TREE " + ("SAH" if strategy == "MEDIAN" else "MEDIAN")))
	tree_label = Label.new()
	tree_label.add_theme_font_size_override("font_size", 13)
	right.add_child(tree_label)
	setup_box = VBoxContainer.new()
	setup_box.add_theme_constant_override("separation", 8)
	right.add_child(setup_box)
	setup_box.add_child(HSeparator.new())
	in_boxes = _spin(setup_box, "Boxes: ", 15, 100000)
	in_rays = _spin(setup_box, "Rays: ", 8, 2000)
	in_seed = _spin(setup_box, "Seed: ", 1, 9999)
	var scene_row := _row(setup_box)
	_button(scene_row, "Create scene", _init_scene)
	cases_button = _button(scene_row, "Edge cases", func():
		sel_ray = ""
		cases_button.text = "Next case"
		_send("CASES"))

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
	cam2d.size = 46.0 if on else SIZE_2D
	cam2d.position = Vector3(0, 100, 0)
	cam3d.h_offset = 8.5 if on else 0.0
	cam2d.h_offset = 5.5 if on else 0.0

# Only changes the camera and floor; the data stays in Java
func _apply_view():
	if dim == 2:
		cam2d.make_current()
	else:
		cam3d.make_current()
	zoom_row.visible = dim == 2
	floor_grid.position.y = -6.5 if dim == 3 else -0.6
	dim_button.text = "View in 2D" if dim == 3 else "View in 3D"

func _init_scene():
	sel_ray = ""
	cases_button.text = "Edge cases" # back to normal mode
	_send("INIT %d %d %d %d" % [int(in_boxes.value), int(in_rays.value), int(in_seed.value), dim])

func _run_bench():
	_leave_build()
	slab_button.button_pressed = false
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
	box_list.deselect_all()

# Only one thing is selected at a time, so picking a box drops the ray.
# The slab view is the exception: there the box list chooses which box to test against the ray.
func _on_box_selected(i: int):
	if not building and not slab_label.visible:
		sel_ray = ""
		steps = []
		step_i = -1
		timer.stop()
		ray_list.deselect_all()
		_show_box(box_list.get_item_metadata(i))
	_draw()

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
	var total: int = scene_data["boxes"].size()
	var tested := "Brute force: %d of %d" % [int(s["tests"]), total] if brute \
		else "BVH: %d\nBrute force: %d" % [int(s["tests"]), total]
	info.text = "[b]Step %d / %d[/b]\n\n%s %s\n\n%s\n\nResult: %s\nBest: %s\n\nBoxes tested\n%s" % [
		step_i + 1, steps.size(), s["kind"], s["id"],
		str(s["calc"]).replace(" | ", "\n"),
		verdict, s["best"], tested]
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
	var text := "[b]Complexity[/b] (N boxes, R rays)\nBrute force: query O(R*N), no build, extra space O(1)\n"
	text += "BVH (median): query about O(R log N), worst O(R*N); build O(N log^2 N), space O(N)\n\n"
	text += "[b]BVH drawbacks[/b]\n- Has to build and store a tree\n- Heavily overlapping boxes: nothing is skipped, can be slower than brute force\n"
	text += "- Moving boxes stretch the nodes until a rebuild\n\n[b]Benchmark[/b] (total ms for all rays)\n"
	for r in rows:
		text += "\n[b]N = %d, R = %d[/b]\nBrute: %.3f ms\nBVH: %.3f ms (%.1fx faster)\nTree build: %.2f ms\nTree nodes: %d\nBoxes tested per ray: %.1f\nMismatches: %d\n" % [
			int(r["n"]), int(r["r"]), r["brute"], r["bvh"],
			r["brute"] / maxf(r["bvh"], 0.000001),
			r["build"], int(r["nodes"]), r["tests"], int(r["wrong"])]
	info.text = text
	trace_legend.visible = false # give the text more room
	tree_label.visible = false

# ---------- mouse ----------
# Clicks on the side panels never arrive here, the panels consume them first
func _unhandled_input(event):
	if event is InputEventMouseButton and event.pressed:
		match event.button_index:
			MOUSE_BUTTON_LEFT:
				_pick(event.position)
			MOUSE_BUTTON_WHEEL_UP:
				_zoom(1.0 / ZOOM_STEP, event.position)
			MOUSE_BUTTON_WHEEL_DOWN:
				_zoom(ZOOM_STEP, event.position)
	elif event is InputEventMouseMotion and event.button_mask & MOUSE_BUTTON_MASK_RIGHT:
		if dim == 3: # rotate around the scene
			cam3d.yaw -= event.relative.x * OrbitCamera.ROTATE_SPEED
			cam3d.pitch = clampf(cam3d.pitch + event.relative.y * OrbitCamera.ROTATE_SPEED,
				deg_to_rad(-89.0), deg_to_rad(89.0))
			cam3d._update_transform()
		else: # top view cannot rotate, so drag it around
			cam2d.position += cam2d.project_position(event.position - event.relative, 100.0) \
				- cam2d.project_position(event.position, 100.0)

func _zoom(factor: float, at: Vector2):
	if dim == 2:
		_zoom_2d(factor, at)
	else:
		cam3d.distance = clampf(cam3d.distance * factor, 2.0, 120.0)
		cam3d._update_transform()

# The point under the mouse stays where it is
func _zoom_2d(factor: float, at: Vector2):
	var before := cam2d.project_position(at, 100.0)
	cam2d.size = clampf(cam2d.size * factor, 4.0, 120.0)
	cam2d.position += before - cam2d.project_position(at, 100.0)

func _screen_center() -> Vector2:
	return get_viewport().get_visible_rect().size * 0.5

func _reset_2d():
	cam2d.size = 46.0 if building else SIZE_2D
	cam2d.position = Vector3(0, 100, 0)

# A ray wins when the mouse is on its line, otherwise the nearest box under the mouse
func _pick(mouse: Vector2):
	# the BVH build and slab views hide most objects, so picking is off there
	if scene_data.is_empty() or building or slab_label.visible:
		return
	var cam: Camera3D = cam3d if dim == 3 else cam2d
	var id := _ray_at(cam, mouse)
	if id != "":
		_on_ray_selected(_select_in(ray_list, id))
		return
	id = _box_at(cam, mouse)
	if id == "":
		box_list.deselect_all()
		_draw()
	else:
		_on_box_selected(_select_in(box_list, id))

# Selects the list row holding this id and scrolls to it
func _select_in(list: ItemList, id: String) -> int:
	for i in list.item_count:
		if list.get_item_metadata(i) == id:
			list.select(i)
			list.ensure_current_is_visible()
			return i
	return -1

# Distance on screen, in pixels, from the mouse to each drawn ray
func _ray_at(cam: Camera3D, mouse: Vector2) -> String:
	var best := ""
	var best_dist := PICK_PIXELS
	var view := cam.get_camera_transform()
	var inverse := view.affine_inverse()
	var limit := -cam.near - 0.01 # the camera looks along -Z
	for r in scene_data["rays"]:
		var o := DataLoader.to_vec3(r["o"])
		var a := inverse * o
		var b := inverse * (o + DataLoader.to_vec3(r["d"]) * 40.0)
		if a.z > limit and b.z > limit:
			continue # completely behind the camera
		# cut off the part behind the camera, it cannot be projected
		if a.z > limit:
			a = a.lerp(b, (limit - a.z) / (b.z - a.z))
		elif b.z > limit:
			b = b.lerp(a, (limit - b.z) / (a.z - b.z))
		var near_point := Geometry2D.get_closest_point_to_segment(mouse,
			cam.unproject_position(view * a), cam.unproject_position(view * b))
		var dist := mouse.distance_to(near_point)
		if dist < best_dist:
			best_dist = dist
			best = r["id"]
	return best

# Same slab test as the Java side, with the ray going from the camera through the mouse
func _box_at(cam: Camera3D, mouse: Vector2) -> String:
	var o := cam.project_ray_origin(mouse)
	var d := cam.project_ray_normal(mouse)
	var best := ""
	var best_t := INF
	for b in scene_data["boxes"]:
		var lo := DataLoader.to_vec3(b["min"])
		var hi := DataLoader.to_vec3(b["max"])
		var near := 0.0
		var far := INF
		for i in 3:
			if absf(d[i]) < 1e-9:
				if o[i] < lo[i] or o[i] > hi[i]:
					far = -1.0
				continue
			var t1: float = (lo[i] - o[i]) / d[i]
			var t2: float = (hi[i] - o[i]) / d[i]
			near = maxf(near, minf(t1, t2))
			far = minf(far, maxf(t1, t2))
		if near <= far and near < best_t:
			best_t = near
			best = b["id"]
	return best

func _show_box(id: String):
	for b in scene_data["boxes"]:
		if b["id"] == id:
			var lo := DataLoader.to_vec3(b["min"])
			var hi := DataLoader.to_vec3(b["max"])
			var crossing := ""
			for r in scene_data["rays"]:
				for h in r["hits"]:
					if h["id"] == id:
						crossing += "\n%s, t = %.2f" % [r["id"], float(h["t"])]
			info.text = "[b]%s[/b]\n\nmin = (%.2f, %.2f, %.2f)\nmax = (%.2f, %.2f, %.2f)\n\nRays crossing it:%s\n\nClick a ray to see each step." % [
				id, lo.x, lo.y, lo.z, hi.x, hi.y, hi.z, crossing if crossing != "" else " none"]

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
	slab_label.visible = false
	info.visible = true
	trace_legend.visible = true
	tree_label.visible = true
	setup_box.visible = not building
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

	# with a box picked and no ray: ray id -> distance t where it enters that box
	var crossing: Dictionary = {}
	if chosen.is_empty():
		for r in scene_data["rays"]:
			for h in r["hits"]:
				if h["id"] == picked_box:
					crossing[r["id"]] = float(h["t"])

	for r in scene_data["rays"]:
		var o := DataLoader.to_vec3(r["o"])
		var d := DataLoader.to_vec3(r["d"])
		var color := Color(RAY, 0.75)
		var radius := 0.03
		if not chosen.is_empty():
			var mine: bool = r["id"] == sel_ray
			color = SELECTED if mine else Color(RAY, 0.08)
			radius = 0.06 if mine else 0.015
		elif not crossing.is_empty():
			var cuts: bool = r["id"] in crossing
			color = SELECTED if cuts else Color(RAY, 0.08)
			radius = 0.06 if cuts else 0.015
			if cuts:
				_point(o + d * crossing[r["id"]], HIT)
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
	if slab_button.button_pressed:
		_draw_slab(chosen)

func _brute_steps():
	if sel_ray == "":
		info.text = "Select a ray first."
		return
	_leave_build()
	slab_button.button_pressed = false
	_send("BRUTE " + sel_ray)

# Median against SAH on the current boxes and rays
func _show_trees(data: Dictionary):
	strategy = data["strategy"]
	tree_button.text = "Use SAH" if strategy == "MEDIAN" else "Use median"
	var text := "In use: %s\n" % ("SAH" if strategy == "SAH" else "median")
	for t in data["trees"]:
		text += "%s: %d nodes, cost %.1f, %.1f boxes/ray\n" % [
			"SAH" if t["name"] == "SAH" else "Median", int(t["nodes"]), t["cost"], t["tests"]]
	tree_label.text = text

# ---------- equations for the slab view ----------
func _equations(o: Vector3, d: Vector3, lo: Vector3, hi: Vector3) -> String:
	var text := "\nRay: P(t) = O + t*D\nO = (%.2f, %.2f, %.2f)\nD = (%.3f, %.3f, %.3f), length 1\n" % [o.x, o.y, o.z, d.x, d.y, d.z]
	text += "\nBox: min <= P(t) <= max\nmin = (%.2f, %.2f, %.2f)\nmax = (%.2f, %.2f, %.2f)\n\n" % [lo.x, lo.y, lo.z, hi.x, hi.y, hi.z]
	text += "t = (face - O) / D\n"
	for i in 3:
		var n: String = ["x", "y", "z"][i]
		if absf(d[i]) < 1e-9:
			text += "%s: D = 0, need %.2f <= %.2f <= %.2f\n" % [n, lo[i], o[i], hi[i]]
			continue
		for face in [lo[i], hi[i]]:
			text += "t%s = (%.2f - %.2f) / %.3f = %.2f\n" % [n, face, o[i], d[i], (face - o[i]) / d[i]]
	return text + "\n"

func _hit_point(o: Vector3, d: Vector3, t: float) -> String:
	var p := o + d * t
	var note := " (origin is inside the box)" if t == 0.0 else ""
	return "\n\nDistance = t = %.2f%s\nHit point = O + t*D = (%.2f, %.2f, %.2f)" % [t, note, p.x, p.y, p.z]

# ---------- coordinate axes ----------
func _build_axes(length := 12.0):
	axes_root = Node3D.new()
	add_child(axes_root)
	var axes := [[Vector3.RIGHT, Color.RED, "X"], [Vector3.UP, Color.GREEN, "Y"], [Vector3.BACK, Color.DODGER_BLUE, "Z"]]
	for a in axes:
		var dir: Vector3 = a[0]
		var color: Color = a[1]

		var mat := StandardMaterial3D.new()
		mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
		mat.albedo_color = color

		var mesh := BoxMesh.new()
		mesh.size = Vector3.ONE * 0.06 + dir * length
		mesh.material = mat
		var line := MeshInstance3D.new()
		line.mesh = mesh
		line.position = dir * length * 0.5
		axes_root.add_child(line)

		var tag := Label3D.new()
		tag.text = a[2]
		tag.modulate = color
		tag.font_size = 96
		tag.outline_size = 16
		tag.billboard = BaseMaterial3D.BILLBOARD_ENABLED
		tag.no_depth_test = true
		tag.position = dir * (length + 0.8)
		axes_root.add_child(tag)

# ---------- slab method ----------
func _draw_slab(ray: Dictionary):
	slab_label.visible = true
	info.visible = false # give the equations the room
	trace_legend.visible = false
	setup_box.visible = false
	var id: String = ray["first"]
	var picked := box_list.get_selected_items()
	if not picked.is_empty():
		id = box_list.get_item_metadata(picked[0])
	var box: Dictionary = {}
	for b in scene_data["boxes"]:
		if b["id"] == id:
			box = b
	if box.is_empty():
		slab_label.text = "This ray hits nothing. Select a box to test it."
		return

	for c in world.get_children():
		world.remove_child(c)
		c.queue_free()

	var lo := DataLoader.to_vec3(box["min"])
	var hi := DataLoader.to_vec3(box["max"])
	if dim == 2:
		_draw_slab_2d(ray, id, lo, hi)
		return
	var o := DataLoader.to_vec3(ray["o"])
	var d := DataLoader.to_vec3(ray["d"])
	var colors := [Color("ff5c5c"), Color("2dd48f"), Color("4da3ff")]
	var pad := (hi - lo) * 0.7
	var near := -INF
	var far := INF
	var parallel_miss := false
	var text := "[b]Slab test: %s[/b]\n" % id + _equations(o, d, lo, hi)

	_edges(lo, hi, 0.035, Color.WHITE, 0.8)
	_tube(o, o + d * 40.0, 0.04, RAY, 1.2)
	_point(o, RAY, "O")

	for i in 3:
		var axis: String = ["X", "Y", "Z"][i]
		var color: Color = colors[i]
		# in 2D the Y planes would cover the whole view, so they are not drawn
		if not (dim == 2 and i == 1):
			for v in [lo[i], hi[i]]:
				_plane(lo - pad, hi + pad, i, v, color)

		if absf(d[i]) < 1e-9:
			var inside: bool = o[i] >= lo[i] and o[i] <= hi[i]
			parallel_miss = parallel_miss or not inside
			text += "t%s: parallel, %s\n" % [axis.to_lower(), "inside slab" if inside else "outside slab"]
			continue
		var t1: float = (lo[i] - o[i]) / d[i]
		var t2: float = (hi[i] - o[i]) / d[i]
		near = maxf(near, minf(t1, t2))
		far = minf(far, maxf(t1, t2))
		text += "[color=#%s]t%s = [%.2f, %.2f][/color]\n" % [color.to_html(false), axis.to_lower(), minf(t1, t2), maxf(t1, t2)]
		for t in [t1, t2]:
			if t >= 0.0:
				_point(o + d * t, color)

	var enter := maxf(near, 0.0)
	var leave := minf(far, 60.0)  # same limit as T_MAX in DemoServer
	text += "\nEnter = max = %.2f\nExit = min = %.2f\n" % [enter, leave]
	if not parallel_miss and enter <= leave:
		var purple := Color("9d7bff")
		_tube(o + d * enter, o + d * leave, 0.12, purple, 2.0)
		_point(o + d * enter, purple, "Enter %.2f" % enter)
		_point(o + d * leave, purple, "Exit %.2f" % leave)
		text += "[color=#2dffa0]Enter <= Exit: HIT[/color]" + _hit_point(o, d, enter)
	else:
		text += "[color=#ff4d6d]MISS[/color]"
	slab_label.text = text

# One face plane of a slab: axis i fixed at value v
func _plane(p: Vector3, q: Vector3, i: int, v: float, color: Color):
	var j := (i + 1) % 3
	var k := (i + 2) % 3
	p[i] = v
	q[i] = v
	var b := p
	b[j] = q[j]
	var c := p
	c[k] = q[k]
	var im := ImmediateMesh.new()
	im.surface_begin(Mesh.PRIMITIVE_TRIANGLES)
	for vertex in [p, b, q, p, q, c]:
		im.surface_add_vertex(vertex)
	im.surface_end()
	var mat := _mat(Color(color, 0.12))
	mat.cull_mode = BaseMaterial3D.CULL_DISABLED
	mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	_mesh(im, Vector3.ZERO, mat)
	for edge in [[p, b], [b, q], [q, c], [c, p]]:
		_tube(edge[0], edge[1], 0.012, color, 0.6)

func _point(pos: Vector3, color: Color, label := ""):
	var sphere := SphereMesh.new()
	sphere.radius = 0.14
	sphere.height = 0.28
	_mesh(sphere, pos, _mat(color, 2.0))
	if label != "":
		var tag := Label3D.new()
		tag.text = label
		tag.billboard = BaseMaterial3D.BILLBOARD_ENABLED
		tag.no_depth_test = true
		tag.font_size = 56
		tag.outline_size = 14
		tag.position = pos + Vector3.UP * 0.5
		world.add_child(tag)

# ---------- slab method, 2D only ----------
func _draw_slab_2d(ray: Dictionary, id: String, lo: Vector3, hi: Vector3):
	var o := DataLoader.to_vec3(ray["o"])
	var d := DataLoader.to_vec3(ray["d"])
	var names := ["x", "y", "z"]
	var colors := [Color("ff5c5c"), Color("2dd48f"), Color("4da3ff")]
	var purple := Color("9d7bff")
	var s := maxf(hi.x - lo.x, hi.z - lo.z)  # all sizes scale with the box
	var y := hi.y + 0.5
	var flat := Vector3(d.x, 0.0, d.z)
	var dir := flat.normalized() if flat.length() > 1e-9 else Vector3.RIGHT
	var side := Vector3(-dir.z, 0.0, dir.x)
	var at := func(t: float) -> Vector3: return Vector3(o.x + d.x * t, y, o.z + d.z * t)

	# 1. compute the intervals
	var near := -INF
	var far := INF
	var near_axis := -1
	var far_axis := -1
	var miss := false
	var spans := {}
	var text := "[b]Slab test: %s[/b]\n" % id + _equations(o, d, lo, hi)
	for i in 3:
		if absf(d[i]) < 1e-9:
			var inside: bool = o[i] >= lo[i] and o[i] <= hi[i]
			miss = miss or not inside
			text += "t%s: parallel, %s\n" % [names[i], "inside slab" if inside else "outside slab"]
			continue
		var t1: float = (lo[i] - o[i]) / d[i]
		var t2: float = (hi[i] - o[i]) / d[i]
		var t_in := minf(t1, t2)
		var t_out := maxf(t1, t2)
		spans[i] = [t_in, t_out]
		if t_in > near:
			near = t_in
			near_axis = i
		if t_out < far:
			far = t_out
			far_axis = i
		text += "[color=#%s]t%s = [%.2f, %.2f][/color]\n" % [colors[i].to_html(false), names[i], t_in, t_out]
	var enter := maxf(near, 0.0)
	var leave := minf(far, 60.0)  # same limit as T_MAX in DemoServer
	var hit := not miss and enter <= leave

	# 2. the slabs: wide bands with dashed borders
	var reach := s * 4.0
	var x0 := lo.x - reach
	var x1 := hi.x + reach
	var z0 := lo.z - reach
	var z1 := hi.z + reach
	_band(lo.x, hi.x, z0, z1, y - 0.2, colors[0])
	_band(x0, x1, lo.z, hi.z, y - 0.1, colors[2])
	for x in [lo.x, hi.x]:
		_dashed(Vector3(x, y, z0), Vector3(x, y, z1), s, colors[0])
	for z in [lo.z, hi.z]:
		_dashed(Vector3(x0, y, z), Vector3(x1, y, z), s, colors[2])
	_tag(Vector3((lo.x + hi.x) * 0.5, y, lo.z - s * 1.3), "X slab", colors[0], s)
	_tag(Vector3(lo.x - s * 1.3, y, (lo.z + hi.z) * 0.5), "Z slab", colors[2], s)
	_edges(lo, hi, 0.035, Color.WHITE, 0.8)

	# 3. the ray
	_tube(at.call(0.0), at.call(40.0), s * 0.012, RAY, 1.0)
	_point(at.call(0.0), RAY)
	_tag(at.call(0.0) + side * s * 0.25, "O", RAY, s)

	# 4. one interval bar per axis: tx on one side of the ray, tz on the other
	for i in [0, 2]:
		if not spans.has(i) or spans[i][1] < 0.0:
			continue
		var off: Vector3 = side * s * (0.45 if i == 0 else -0.45)
		var from_t: float = maxf(spans[i][0], 0.0)
		_tube(at.call(from_t) + off, at.call(spans[i][1]) + off, s * 0.03, colors[i], 1.2)
		for k in 2:
			var t: float = spans[i][k]
			if t < 0.0:
				continue
			var p: Vector3 = at.call(t)
			_tube(p, p + off, s * 0.006, colors[i], 0.4)
			_point(p, colors[i])
			_point(p + off, colors[i])
			var label := "t%s %s %.2f" % [names[i], "in" if k == 0 else "out", t]
			if hit and k == 0 and i == near_axis and near >= 0.0:
				label = "ENTER = " + label
			if hit and k == 1 and i == far_axis and far <= 60.0:
				label = "EXIT = " + label
			# "in" text grows backwards, "out" text grows forwards, so they never overlap
			var backwards := (k == 0) == (dir.x >= 0.0)
			var align := HORIZONTAL_ALIGNMENT_RIGHT if backwards else HORIZONTAL_ALIGNMENT_LEFT
			_tag(p + off * 1.5, label, colors[i], s, align)

	# 5. the overlap of all intervals
	text += "\nEnter = max = %.2f\nExit = min = %.2f\n" % [enter, leave]
	if hit:
		_tube(at.call(enter), at.call(leave), s * 0.05, purple, 2.0)
		_point(at.call(enter), purple)
		_point(at.call(leave), purple)
		text += "[color=#2dffa0]Enter <= Exit: HIT[/color]" + _hit_point(o, d, enter)
	else:
		text += "[color=#ff4d6d]MISS[/color]"
	slab_label.text = text

func _band(x0: float, x1: float, z0: float, z1: float, y: float, color: Color):
	var im := ImmediateMesh.new()
	im.surface_begin(Mesh.PRIMITIVE_TRIANGLES)
	for v in [Vector2(x0, z0), Vector2(x1, z0), Vector2(x1, z1), Vector2(x0, z0), Vector2(x1, z1), Vector2(x0, z1)]:
		im.surface_add_vertex(Vector3(v.x, y, v.y))
	im.surface_end()
	var mat := _mat(Color(color, 0.14))
	mat.cull_mode = BaseMaterial3D.CULL_DISABLED
	mat.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	_mesh(im, Vector3.ZERO, mat)

func _dashed(a: Vector3, b: Vector3, s: float, color: Color):
	var length := a.distance_to(b)
	var u := (b - a) / length
	var step := s * 0.25
	for n in int(length / step):
		var p := a + u * (n * step)
		_tube(p, p + u * step * 0.55, s * 0.01, color, 0.6)  # was s * 0.006

func _tag(pos: Vector3, text: String, color: Color, s: float, align := HORIZONTAL_ALIGNMENT_CENTER):
	var tag := Label3D.new()
	tag.text = text
	tag.billboard = BaseMaterial3D.BILLBOARD_ENABLED
	tag.no_depth_test = true
	tag.font_size = 56
	tag.outline_size = 14
	tag.pixel_size = s * 0.0035
	tag.modulate = color.lightened(0.35)
	tag.horizontal_alignment = align
	tag.position = pos
	world.add_child(tag)
