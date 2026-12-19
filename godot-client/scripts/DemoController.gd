class_name DemoController
extends CanvasLayer

signal step_changed(data: Dictionary)

const SCENARIOS_ROOT := "res://../shared-data/scenarios/"
# Add one line here when Java exports a new scenario folder
const SCENARIOS := ["ab_t2_t5", "dynamic_move_box_a", "occluded_cluster_50",
		"edge_miss", "edge_tie_break", "edge_axis_parallel", "edge_origin_inside",
		"maze_sweep"]

var _picker: OptionButton
var _back: Button
var _next: Button
var _step_label: Label
var _scenario := ""
var _step := 1
var _step_count := 0

func _ready():
	var bar := HBoxContainer.new()
	bar.anchor_left = 1.0
	bar.anchor_right = 1.0
	bar.offset_left = -500.0
	bar.offset_right = -12.0
	bar.offset_top = 12.0
	add_child(bar)
	_picker = OptionButton.new()
	_picker.custom_minimum_size = Vector2(190, 0)
	_picker.focus_mode = Control.FOCUS_NONE
	for s in SCENARIOS:
		_picker.add_item(s)
	_picker.item_selected.connect(_on_scenario_selected)
	bar.add_child(_picker)
	_back = _make_button("Back", bar)
	_back.pressed.connect(func(): _go_to(_step - 1))
	_next = _make_button("Next step", bar)
	_next.pressed.connect(func(): _go_to(_step + 1))
	var reset := _make_button("Reset", bar)
	reset.pressed.connect(func(): _go_to(1))
	_step_label = Label.new()
	bar.add_child(_step_label)

func start():
	_select(SCENARIOS[0])

func _make_button(text: String, parent: Node) -> Button:
	var b := Button.new()
	b.text = text
	b.focus_mode = Control.FOCUS_NONE
	parent.add_child(b)
	return b

func _on_scenario_selected(index: int):
	_select(SCENARIOS[index])

func _step_folder(n: int) -> String:
	return SCENARIOS_ROOT + _scenario + "/step_%d/" % n

func _select(scenario_name: String):
	_scenario = scenario_name
	_step_count = 0
	while FileAccess.file_exists(_step_folder(_step_count + 1) + "ray_result.json"):
		_step_count += 1
	if _step_count == 0:
		push_error("No steps found for scenario: %s" % _scenario)
		_update_ui()
		return
	_go_to(1)

func _go_to(n: int):
	if _step_count == 0:
		return
	_step = clampi(n, 1, _step_count)
	var data := DataLoader.load_all(_step_folder(_step))
	if not data.is_empty():
		step_changed.emit(data)
	_update_ui()

func _update_ui():
	_back.disabled = _step <= 1 or _step_count == 0
	_next.disabled = _step >= _step_count
	_step_label.text = "  Step %d / %d" % [_step, _step_count] if _step_count > 0 else "  No data"
