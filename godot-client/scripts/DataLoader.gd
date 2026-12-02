class_name DataLoader

static func load_json(path: String) -> Dictionary:
	var text := FileAccess.get_file_as_string(path)
	if text.is_empty():
		push_error("Khong doc duoc file: %s (ma loi %d)" % [path, FileAccess.get_open_error()])
		return {}
	var data = JSON.parse_string(text)
	if data == null or typeof(data) != TYPE_DICTIONARY:
		push_error("JSON loi hoac sai dinh dang: %s" % path)
		return {}
	return data

static func to_vec3(a: Array) -> Vector3:
	return Vector3(a[0], a[1], a[2])
