// Renders DuoRemote's 1024 px app icon: a remote's click pad split by the hinge,
// top half lit like the TV picture, bottom half the remote — the laptop mirror idea.
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let S: CGFloat = 1024
let cs = CGColorSpace(name: CGColorSpace.displayP3)!
let ctx = CGContext(data: nil, width: Int(S), height: Int(S), bitsPerComponent: 8, bytesPerRow: 0,
                    space: cs, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
func c(_ r: CGFloat, _ g: CGFloat, _ b: CGFloat, _ a: CGFloat = 1) -> CGColor { CGColor(colorSpace: cs, components: [r/255, g/255, b/255, a])! }
func grad(_ cols: [CGColor], _ locs: [CGFloat]) -> CGGradient { CGGradient(colorsSpace: cs, colors: cols as CFArray, locations: locs)! }

// Background: graphite, lighter at the top (CG's origin is bottom-left).
ctx.drawLinearGradient(grad([c(14,16,22), c(40,44,56)], [0, 1]), start: CGPoint(x: 0, y: 0), end: CGPoint(x: 0, y: S), options: [])

let center = CGPoint(x: S/2, y: S/2)
let R: CGFloat = 330          // pad radius
let gap: CGFloat = 18         // the hinge
let pad = CGPath(ellipseIn: CGRect(x: center.x - R, y: center.y - R, width: 2*R, height: 2*R), transform: nil)

// Soft shadow under the pad.
ctx.saveGState()
ctx.setShadow(offset: CGSize(width: 0, height: -24), blur: 60, color: c(0,0,0,0.55))
ctx.addPath(pad); ctx.setFillColor(c(20,22,28)); ctx.fillPath()
ctx.restoreGState()

// Top half: the TV picture, a cool glow.
ctx.saveGState()
ctx.addPath(pad); ctx.clip()
ctx.clip(to: CGRect(x: 0, y: center.y + gap/2, width: S, height: S))
ctx.drawLinearGradient(grad([c(70,110,245), c(150,190,255)], [0, 1]),
                       start: CGPoint(x: 0, y: center.y), end: CGPoint(x: 0, y: center.y + R), options: [])
ctx.drawRadialGradient(grad([c(255,255,255,0.45), c(255,255,255,0)], [0, 1]),
                       startCenter: CGPoint(x: center.x - 90, y: center.y + 190), startRadius: 0,
                       endCenter: CGPoint(x: center.x - 90, y: center.y + 190), endRadius: 260, options: [])
ctx.restoreGState()

// Bottom half: the remote's glass pad.
ctx.saveGState()
ctx.addPath(pad); ctx.clip()
ctx.clip(to: CGRect(x: 0, y: 0, width: S, height: center.y - gap/2))
ctx.drawLinearGradient(grad([c(30,33,42), c(62,67,82)], [0, 1]),
                       start: CGPoint(x: 0, y: center.y - R), end: CGPoint(x: 0, y: center.y), options: [])
ctx.restoreGState()

// Rim light around the pad.
ctx.addPath(pad); ctx.setStrokeColor(c(255,255,255,0.16)); ctx.setLineWidth(4); ctx.strokePath()

// The touch point on the remote half.
let dot: CGFloat = 40
ctx.saveGState()
ctx.setShadow(offset: .zero, blur: 28, color: c(255,255,255,0.7))
ctx.setFillColor(c(255,255,255))
ctx.fillEllipse(in: CGRect(x: center.x - dot/2, y: center.y - R/2 - dot/2, width: dot, height: dot))
ctx.restoreGState()

let out = URL(fileURLWithPath: CommandLine.arguments[1])
let dest = CGImageDestinationCreateWithURL(out as CFURL, UTType.png.identifier as CFString, 1, nil)!
CGImageDestinationAddImage(dest, ctx.makeImage()!, nil)
precondition(CGImageDestinationFinalize(dest), "PNG write failed")
