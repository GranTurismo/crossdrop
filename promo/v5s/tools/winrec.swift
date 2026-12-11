// Records ONE window (by CGWindowID) with ScreenCaptureKit, whatever covers it, to an H.264 .mov.
// usage: winrec <windowId> <seconds> <out.mov>
// Prints "FIRST <unix time>" when the first frame arrives (for syncing with other recordings).
import Foundation
import ScreenCaptureKit
import AVFoundation
import CoreMedia
import AppKit
_ = NSApplication.shared

let args = CommandLine.arguments
guard args.count == 4, let wid = UInt32(args[1]), let secs = Double(args[2]) else {
    print("usage: winrec <windowId> <seconds> <out.mov>"); exit(2)
}
let outURL = URL(fileURLWithPath: args[3])
try? FileManager.default.removeItem(at: outURL)

final class Rec: NSObject, SCStreamOutput, SCStreamDelegate {
    let writer: AVAssetWriter
    let input: AVAssetWriterInput
    var started = false
    var frames = 0
    let q = DispatchQueue(label: "rec")
    init(url: URL, w: Int, h: Int) throws {
        writer = try AVAssetWriter(outputURL: url, fileType: .mov)
        input = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: w, AVVideoHeightKey: h,
            AVVideoCompressionPropertiesKey: [AVVideoAverageBitRateKey: 60_000_000,
                                              AVVideoExpectedSourceFrameRateKey: 60],
        ])
        input.expectsMediaDataInRealTime = true
        writer.add(input)
    }
    func stream(_ stream: SCStream, didOutputSampleBuffer sb: CMSampleBuffer, of type: SCStreamOutputType) {
        guard type == .screen, sb.isValid,
              let att = (CMSampleBufferGetSampleAttachmentsArray(sb, createIfNecessary: false) as? [[SCStreamFrameInfo: Any]])?.first,
              let raw = att[.status] as? Int, SCFrameStatus(rawValue: raw) == .complete else { return }
        if !started {
            writer.startWriting()
            writer.startSession(atSourceTime: CMSampleBufferGetPresentationTimeStamp(sb))
            started = true
            print(String(format: "FIRST %.3f", Date().timeIntervalSince1970)); fflush(stdout)
        }
        if input.isReadyForMoreMediaData { input.append(sb); frames += 1 }
    }
    func stream(_ stream: SCStream, didStopWithError error: Error) { print("STOPPED \(error)") }
}

Task {
    do {
        let content = try await SCShareableContent.excludingDesktopWindows(false, onScreenWindowsOnly: false)
        guard let win = content.windows.first(where: { $0.windowID == wid }) else { print("no window \(wid)"); exit(1) }
        let scale = 2
        let w = Int(win.frame.width) * scale, h = Int(win.frame.height) * scale
        let cfg = SCStreamConfiguration()
        cfg.width = w; cfg.height = h
        cfg.minimumFrameInterval = CMTime(value: 1, timescale: 60)
        cfg.showsCursor = false
        cfg.queueDepth = 8
        cfg.pixelFormat = kCVPixelFormatType_32BGRA
        let filter = SCContentFilter(desktopIndependentWindow: win)
        let rec = try Rec(url: outURL, w: w, h: h)
        let stream = SCStream(filter: filter, configuration: cfg, delegate: rec)
        try stream.addStreamOutput(rec, type: .screen, sampleHandlerQueue: rec.q)
        try await stream.startCapture()
        print("RECORDING \(w)x\(h)"); fflush(stdout)
        try await Task.sleep(nanoseconds: UInt64(secs * 1e9))
        try await stream.stopCapture()
        rec.q.sync {}
        rec.input.markAsFinished()
        await rec.writer.finishWriting()
        print(String(format: "DONE frames=%d end=%.3f", rec.frames, Date().timeIntervalSince1970))
        exit(0)
    } catch { print("ERROR \(error)"); exit(1) }
}
RunLoop.main.run()
