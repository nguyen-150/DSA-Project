extends Node3D

var proc: Dictionary
var pipe: FileAccess
var err_pipe: FileAccess
var buf := PackedByteArray()
var scene_data: Dictionary = {}
var steps: Array = []
var step_i := -1
var sel_ray := ""
var dim := 3
var world: Node3D
var cam3d: OrbitCamera
var cam2d: Camera3D
var ray_list: ItemList
var box_list: ItemList
var info: RichTextLabel
var in_boxes: SpinBox
var in_rays: SpinBox
var in_seed: SpinBox
var timer: Timer

func _ready():
	cam3d = OrbitCamera.new()
	add_child(cam3d)
	cam3d.focus(Vector3.ZERO, 34.0)
	cam2d = Camera3D.new()
	cam2d.projection = Camera3D.PROJECTION_ORTHOGONAL
	cam2d.rotation_degrees = Vector3(-90, 0, 0)
	cam2d.position = Vector3(0, 100, 0)
	cam2d.size = 32.0
	add_child(cam2d)
	cam3d.make_current()
	world = Node3D.new()
	add_child(world)
	_build_ui()
	_start_java()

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
	var n: int = pipe.get_length() # bytes waiting to be read
	if n > 0:
		buf.append_array(pipe.get_buffer(n))
	var end := buf.find(10) # 10 is the newline character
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
		steps = []
		step_i = -1
		timer.stop()
		_fill_lists()
		_draw()
		info.text = "Select a ray to see each step."
	elif data["type"] == "trace":
		steps = data["steps"]
		step_i = -1
		_draw()
		info.text = "%s: %d steps. Press Next step." % [sel_ray, steps.size()]
	elif data["type"] == "bench":
		_show_bench(data["rows"])
	else:
		info.text = "Error from Java: %s" % data["msg"]

# ---------- UI ----------
func _panel(left: bool) -> VBoxContainer:
	var layer := CanvasLayer.new()
	add_child(layer)
	var panel := PanelContainer.new()
	layer.add_child(panel)
	panel.anchor_bottom = 1.0
	if left:
		panel.offset_right = 270.0
	else:
		panel.anchor_left = 1.0
		panel.anchor_right = 1.0
		panel.offset_left = -330.0
	var box := VBoxContainer.new()
	panel.add_child(box)
	return box

func _button(parent: Node, text: String, action: Callable):
	var b := Button.new()
	b.text = text
	b.pressed.connect(action)
	parent.add_child(b)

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
	var left := _panel(true)
	in_boxes = _spin(left, "Boxes: ", 15, 100000)
	in_rays = _spin(left, "Rays: ", 8, 2000)
	in_seed = _spin(left, "Seed: ", 1, 9999)
	_button(left, "Create scene", func(): _init_scene(dim))
	_button(left, "Switch 2D / 3D", func(): _init_scene(5 - dim))
	_button(left, "Benchmark", _run_bench)
	_button(left, "Add ray", func(): _send("ADD_RAY"))
	_button(left, "Delete selected ray", func(): _delete(ray_list, "DEL_RAY"))
	ray_list = _list(left)
	ray_list.allow_reselect = true # so the same ray can be traced again
	ray_list.item_selected.connect(_on_ray_selected)
	_button(left, "Add box", func(): _send("ADD_BOX"))
	_button(left, "Delete selected box", func(): _delete(box_list, "DEL_BOX"))
	box_list = _list(left)
	var right := _panel(false)
	_button(right, "Previous step", func(): _go(step_i - 1))
	_button(right, "Next step", func(): _go(step_i + 1))
	_button(right, "Play / Pause", _toggle_play)
	info = RichTextLabel.new()
	info.size_flags_vertical = Control.SIZE_EXPAND_FILL
	right.add_child(info)
	timer = Timer.new()
	timer.wait_time = 0.7
	timer.timeout.connect(func(): _go(step_i + 1))
	add_child(timer)

func _init_scene(new_dim: int):
	sel_ray = ""
	if new_dim == 2:
		cam2d.make_current()
	else:
		cam3d.make_current()
	cam3d.set_process_unhandled_input(new_dim == 3)
	_send("INIT %d %d %d %d" % [int(in_boxes.value), int(in_rays.value), int(in_seed.value), new_dim])

func _run_bench():
	info.text = "Measuring..."
	_send("BENCH %d %d" % [int(in_boxes.value), int(in_rays.value)])

func _delete(list: ItemList, cmd: String):
	var picked := list.get_selected_items()
	if picked.is_empty():
		return
	if cmd == "DEL_RAY":
		sel_ray = ""
	_send("%s %s" % [cmd, list.get_item_metadata(picked[0])])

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

func _on_ray_selected(i: int):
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
	var s: Dictionary = steps[step_i]
	var verdict := "miss or farther than limit"
	if s["kind"] == "prune":
		verdict = "skip the whole branch"
	elif s["t"] != null:
		verdict = "hit, t = %.2f" % float(s["t"])
	info.text = "Step %d / %d\n\n%s %s\n\n%s\n\nResult: %s\nBest: %s\n\nBoxes tested\nBVH: %d\nBrute force: %d" % [
		step_i + 1, steps.size(), s["kind"], s["id"],
		str(s["calc"]).replace(" | ", "\n"),
		verdict, s["best"], int(s["tests"]), scene_data["boxes"].size()]
	_draw()

func _show_bench(rows: Array):
	var text := "BENCHMARK (total ms for all rays)\n"
	for r in rows:
		text += "\nN = %d, R = %d\nBrute: %.3f ms\nBVH: %.3f ms (%.1fx faster)\nTree build: %.2f ms\nTree nodes: %d\nBoxes tested per ray: %.1f\nMismatches: %d\n" % [
			int(r["n"]), int(r["r"]), r["brute"], r["bvh"],
			r["brute"] / maxf(r["bvh"], 0.000001),
			r["build"], int(r["nodes"]), r["tests"], int(r["wrong"])]
	info.text = text

# ---------- drawing ----------
func _mat(color: Color) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.albedo_color = color
	m.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	if color.a < 1.0:
		m.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	return m

func _mesh(mesh: Mesh, pos: Vector3, color: Color):
	var node := MeshInstance3D.new()
	node.mesh = mesh
	node.material_override = _mat(color)
	node.position = pos
	world.add_child(node)

func _line(points: Array, color: Color):
	var im := ImmediateMesh.new()
	im.surface_begin(Mesh.PRIMITIVE_LINES)
	for p in points:
		im.surface_add_vertex(p)
	im.surface_end()
	_mesh(im, Vector3.ZERO, color)

func _wire(a: Vector3, b: Vector3, color: Color):
	var pts: Array = []
	for i in 8:
		for bit in [1, 2, 4]:
			if i & bit == 0:
				for j in [i, i | bit]:
					pts.append(Vector3(b.x if j & 1 else a.x, b.y if j & 2 else a.y, b.z if j & 4 else a.z))
	_line(pts, color)

func _draw():
	for c in world.get_children():
		world.remove_child(c)
		c.queue_free()
	if scene_data.is_empty():
		return
	var chosen: Dictionary = {}
	for r in scene_data["rays"]:
		if r["id"] == sel_ray:
			chosen = r
	var hit_ids: Array = []
	if not chosen.is_empty():
		for h in chosen["hits"]:
			hit_ids.append(h["id"])
	for b in scene_data["boxes"]:
		var lo := DataLoader.to_vec3(b["min"])
		var hi := DataLoader.to_vec3(b["max"])
		var color := Color(0.4, 0.6, 1.0, 0.35)
		if not chosen.is_empty():
			if b["id"] == chosen["first"]:
				color = Color(0.2, 0.9, 0.3, 0.8)
			elif b["id"] in hit_ids:
				color = Color(1.0, 0.85, 0.1, 0.5)
			else:
				color = Color(0.6, 0.6, 0.6, 0.2)
		var mesh := BoxMesh.new()
		mesh.size = hi - lo
		_mesh(mesh, (lo + hi) * 0.5, color)
	for r in scene_data["rays"]:
		var o := DataLoader.to_vec3(r["o"])
		var d := DataLoader.to_vec3(r["d"])
		var color := Color(1, 1, 0, 0.6)
		if not chosen.is_empty():
			color = Color.WHITE if r["id"] == sel_ray else Color(1, 1, 0, 0.1)
		_line([o, o + d * 40.0], color)
	if not chosen.is_empty():
		var o := DataLoader.to_vec3(chosen["o"])
		var d := DataLoader.to_vec3(chosen["d"])
		for h in chosen["hits"]:
			var dot := SphereMesh.new()
			dot.radius = 0.18
			dot.height = 0.36
			_mesh(dot, o + d * float(h["t"]), Color.GREEN if h["id"] == chosen["first"] else Color.ORANGE)
	if step_i >= 0 and not chosen.is_empty():
		var s: Dictionary = steps[step_i]
		var color := Color.RED if s["kind"] == "prune" else Color.ORANGE
		_wire(DataLoader.to_vec3(s["min"]), DataLoader.to_vec3(s["max"]), color)
		if s["best_t"] != null:
			var o := DataLoader.to_vec3(chosen["o"])
			var d := DataLoader.to_vec3(chosen["d"])
			_line([o, o + d * float(s["best_t"])], Color.CYAN)
