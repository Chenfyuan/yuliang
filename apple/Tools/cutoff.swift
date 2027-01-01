// 认一遍截图上的字，有“…”就是没放下。用法：swift apple/Tools/cutoff.swift 截图.png…
import AppKit
import Vision

var bad = 0
if CommandLine.arguments.count < 2 { print("::error::一张截图都没有"); bad += 1 }
for path in CommandLine.arguments.dropFirst() {
    guard let image = NSImage(contentsOfFile: path)?.cgImage(forProposedRect: nil, context: nil, hints: nil) else { print("::error::打不开 \(path)"); bad += 1; continue }
    let request = VNRecognizeTextRequest()
    (request.recognitionLevel, request.recognitionLanguages, request.usesLanguageCorrection) = (.accurate, ["zh-Hans", "en-US"], false)
    try VNImageRequestHandler(cgImage: image).perform([request])
    let lines = (request.results ?? []).compactMap { $0.topCandidates(1).first?.string }
    let name = URL(filePath: path).lastPathComponent
    if lines.count < 3 { print("::error::\(name) 上几乎没有字"); bad += 1 }
    for line in lines where line.contains("…") || line.contains("...") || line.contains("⋯") || line.contains("•••") {
        print("::error::\(name) 有字没放下：\(line)")
        bad += 1
    }
}
print(bad == 0 ? "截图上的字都放得下" : "\(bad) 处要改")
exit(bad == 0 ? 0 : 1)
