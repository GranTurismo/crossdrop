import CoreGraphics
let list = CGWindowListCopyWindowInfo([.optionAll], kCGNullWindowID) as! [[String: Any]]
for w in list {
  let owner = w[kCGWindowOwnerName as String] as? String ?? ""
  let name = w[kCGWindowName as String] as? String ?? ""
  let layer = w[kCGWindowLayer as String] as? Int ?? 0
  if (owner.lowercased().contains("java") || owner.contains("CrossDrop") || name.contains("CrossDrop")) && layer == 0 {
    let b = w[kCGWindowBounds as String] as? [String: Any] ?? [:]
    print(w[kCGWindowNumber as String]!, owner, "|", name, b["X"]!, b["Y"]!, b["Width"]!, b["Height"]!, w[kCGWindowOwnerPID as String]!)
  }
}
