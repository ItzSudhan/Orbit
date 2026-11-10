// Renders the Orbit app icon (1024×1024 PNG) with CoreGraphics.
// Usage: swift make-icon.swift <out.png>
import AppKit
import CoreGraphics

let out = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "icon.png"
let S: CGFloat = 1024
let cs = CGColorSpace(name: CGColorSpace.sRGB)!
let ctx = CGContext(data: nil, width: Int(S), height: Int(S), bitsPerComponent: 8, bytesPerRow: 0, space: cs,
                    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!

func color(_ r: CGFloat, _ g: CGFloat, _ b: CGFloat, _ a: CGFloat = 1) -> CGColor { CGColor(srgbRed: r, green: g, blue: b, alpha: a) }

// Squircle-ish plate (Big Sur grid: 824pt plate centred, radius ~185).
let plate = CGRect(x: 100, y: 100, width: 824, height: 824)
let platePath = CGPath(roundedRect: plate, cornerWidth: 186, cornerHeight: 186, transform: nil)

// Drop shadow
ctx.saveGState()
ctx.setShadow(offset: CGSize(width: 0, height: -14), blur: 40, color: color(0, 0, 0, 0.5))
ctx.addPath(platePath); ctx.setFillColor(color(0.05, 0.04, 0.12)); ctx.fillPath()
ctx.restoreGState()

// Plate gradient
ctx.saveGState()
ctx.addPath(platePath); ctx.clip()
let bg = CGGradient(colorsSpace: cs, colors: [color(0.16, 0.06, 0.32), color(0.04, 0.10, 0.26), color(0.02, 0.02, 0.08)] as CFArray, locations: [0, 0.55, 1])!
ctx.drawLinearGradient(bg, start: CGPoint(x: 150, y: 924), end: CGPoint(x: 874, y: 100), options: [])
// Aurora blobs
func blob(_ c: CGPoint, _ r: CGFloat, _ col: CGColor) {
    let g = CGGradient(colorsSpace: cs, colors: [col, col.copy(alpha: 0)!] as CFArray, locations: [0, 1])!
    ctx.drawRadialGradient(g, startCenter: c, startRadius: 0, endCenter: c, endRadius: r, options: [])
}
blob(CGPoint(x: 260, y: 780), 420, color(0.58, 0.30, 1.0, 0.55))
blob(CGPoint(x: 820, y: 260), 420, color(0.20, 0.85, 1.0, 0.40))
blob(CGPoint(x: 760, y: 820), 300, color(1.0, 0.35, 0.70, 0.35))

let c = CGPoint(x: 512, y: 512)
// Orbit ellipse (tilted)
ctx.saveGState()
ctx.translateBy(x: c.x, y: c.y)
ctx.rotate(by: -0.42)
let orbitRect = CGRect(x: -330, y: -128, width: 660, height: 256)
ctx.setShadow(offset: .zero, blur: 30, color: color(0.3, 0.9, 1, 0.9))
ctx.setLineWidth(18)
ctx.addEllipse(in: orbitRect)
ctx.replacePathWithStrokedPath()
ctx.clip()
let og = CGGradient(colorsSpace: cs, colors: [color(0.30, 0.92, 1.0), color(0.58, 0.45, 1.0), color(1.0, 0.38, 0.72)] as CFArray, locations: [0, 0.5, 1])!
ctx.drawLinearGradient(og, start: CGPoint(x: -330, y: 0), end: CGPoint(x: 330, y: 0), options: [])
ctx.restoreGState()

// Core glow + core
blob(c, 250, color(0.35, 0.90, 1.0, 0.65))
ctx.saveGState()
ctx.setShadow(offset: .zero, blur: 50, color: color(0.6, 0.95, 1, 1))
let coreR: CGFloat = 112
ctx.addEllipse(in: CGRect(x: c.x - coreR, y: c.y - coreR, width: coreR * 2, height: coreR * 2))
ctx.clip()
let cg = CGGradient(colorsSpace: cs, colors: [color(1, 1, 1), color(0.70, 0.95, 1.0), color(0.35, 0.60, 1.0)] as CFArray, locations: [0, 0.5, 1])!
ctx.drawRadialGradient(cg, startCenter: CGPoint(x: c.x - 30, y: c.y + 36), startRadius: 0, endCenter: c, endRadius: coreR, options: [])
ctx.restoreGState()

// Planet on the orbit
let a: CGFloat = 0.55
let px = cos(a) * 330, py = sin(a) * 128
let pr = CGPoint(x: c.x + px * cos(-0.42) - py * sin(-0.42), y: c.y + px * sin(-0.42) + py * cos(-0.42))
blob(pr, 110, color(1.0, 0.40, 0.75, 0.8))
ctx.saveGState()
ctx.setShadow(offset: .zero, blur: 24, color: color(1, 0.4, 0.75, 1))
ctx.setFillColor(color(1.0, 0.55, 0.82))
ctx.fillEllipse(in: CGRect(x: pr.x - 46, y: pr.y - 46, width: 92, height: 92))
ctx.restoreGState()

// Small moon
let m = CGPoint(x: c.x - 250, y: c.y + 210)
ctx.setFillColor(color(0.6, 0.95, 1, 0.9))
ctx.fillEllipse(in: CGRect(x: m.x - 16, y: m.y - 16, width: 32, height: 32))

// Gloss
let gloss = CGGradient(colorsSpace: cs, colors: [color(1, 1, 1, 0.14), color(1, 1, 1, 0)] as CFArray, locations: [0, 1])!
ctx.drawLinearGradient(gloss, start: CGPoint(x: 512, y: 924), end: CGPoint(x: 512, y: 560), options: [])
ctx.restoreGState()

// Rim
ctx.addPath(platePath)
ctx.setStrokeColor(color(1, 1, 1, 0.16))
ctx.setLineWidth(3)
ctx.strokePath()

let img = ctx.makeImage()!
let rep = NSBitmapImageRep(cgImage: img)
try! rep.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: out))
print("wrote \(out)")
