#!/usr/bin/env python3
"""Draws the boxes of a scoreboard and a tab list with the two shaders, as Minecraft 26.3 does, and checks every pixel.
usage: python3 pack/rounded/try.py [picture.png]     needs moderngl, numpy and pillow"""
import os, sys
import moderngl, numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ctx = moderngl.create_context(standalone=True, backend="egl")
src = lambda n: open(f"{HERE}/gui.{n}").read().replace("gl_VertexIndex", "gl_VertexID")  # as the game does for OpenGL
prog = ctx.program(vertex_shader=src("vsh"), fragment_shader=src("fsh"))
TAB, TITLE, LINES = (0, 0, 0, 128), (0, 0, 0, 102), (0, 0, 0, 76)


def draw(win, scale, boxes, before=0, shift=0):
    """boxes: (x0, y0, x1, y1, colour). before: how many other boxes are in the buffer ahead of these. shift: how many
    loose corners are ahead of everything, as when the game or a mod puts something else in the same buffer."""
    w, h = win[0] / scale, win[1] / scale
    data, index = bytes(16) * shift, []
    for n, (x0, y0, x1, y1, c) in enumerate([(0, 0, 0, 0, (0, 0, 0, 0))] * before + boxes):
        for x, y in ((x0, y0), (x0, y1), (x1, y1), (x1, y0)):
            data += np.array([x, y, 0], "f4").tobytes() + bytes(c)
        index += [shift + 4 * n + i for i in (0, 1, 2, 2, 3, 0)]
    eye = np.eye(4, dtype="f4")
    prog["DynamicTransforms"].binding, prog["Projection"].binding = 0, 1
    one = ctx.buffer(eye.tobytes() * 2 + np.array([1, 1, 1, 1, 0, 0, 0, 0], "f4").tobytes()); one.bind_to_uniform_block(0)
    two = ctx.buffer(np.array([2 / w, 0, 0, 0, 0, -2 / h, 0, 0, 0, 0, -1, 0, -1, 1, 0, 1], "f4").tobytes()); two.bind_to_uniform_block(1)
    fbo = ctx.simple_framebuffer(win, 4)
    fbo.use(); fbo.clear(1, 1, 1, 1)
    ctx.disable(moderngl.BLEND)
    corners, order = ctx.buffer(data), ctx.buffer(np.array(index, "i4").tobytes())
    vao = ctx.vertex_array(prog, [(corners, "3f4 4f1", "Position", "Color")], order)
    vao.render()
    out = np.frombuffer(fbo.read(components=4), "u1").reshape(win[1], win[0], 4)[::-1, :, 3].copy()
    for x in (vao, corners, order, one, two, *fbo.color_attachments, fbo.depth_attachment, fbo):
        x.release()
    return out


def wanted(win, scale, boxes):
    """The same by hand: every box whole, less five pixels at each corner named in the sixth field."""
    out = np.full((win[1], win[0]), 255, "u1")
    for x0, y0, x1, y1, c, corners in boxes:
        s = scale
        out[y0 * s:y1 * s, x0 * s:x1 * s] = c[3]
        for v, hz in corners:
            for dx, dy in ((0, 0), (1, 0), (2, 0), (0, 1), (0, 2)):
                x, y = x0 + dx if hz == "l" else x1 - 1 - dx, y0 + dy if v == "t" else y1 - 1 - dy
                out[y * s:y * s + s, x * s:x * s + s] = 255
    return out


def scene(w, width, header, names, footer, side, rows):
    mid, half = w // 2, width // 2
    y, out = 10, []
    for lines, corners in ((header, ("tl", "tr")), (names, ()), (footer, ("bl", "br"))):
        top, high = y - 1, 9 * lines + 1
        out.append((mid - half - 1, top, mid + half + 1, top + high, TAB, corners))
        y += 9 * lines + 1
    top = max(y, 120) + 3  # under the tab list, so that they never cover each other here
    out += [(w - 1 - side, top, w - 1, top + 9, TITLE, ("tl", "tr")), (w - 1 - side, top + 9, w - 1, top + 9 + 9 * rows, LINES, ("bl", "br"))]
    return out


count = 0
for win in ((1920, 1009), (1920, 1080), (2560, 1440), (1366, 768), (1280, 719), (854, 480)):
    for scale in (1, 2, 3, 4):
        w = -(-win[0] // scale)
        for width, header, names, footer, side, rows in ((191, 7, 1, 2, 81, 12), (230, 8, 2, 3, 130, 12), (187, 7, 3, 3, 97, 5), (150, 8, 19, 2, 61, 1)):
            if w < 300:
                continue
            boxes = scene(w, width, header, names, footer, side, rows)
            # Boxes that look a little like them and must stay whole: chat, a name's row, a dark screen, one off the middle.
            other = [(2, 230, 200, 239, (0, 0, 0, 127), ()), (2, 240, 200, 249, (0, 0, 0, 102), ()), (30, 20, 60, 47, TAB, ()), (w - 80, 60, w - 3, 69, TITLE, ()), (5, 100, 15, 110, (255, 0, 0, 128), ())]
            other = [o for o in other if o[3] * scale <= win[1]]
            boxes = [b for b in boxes if b[3] * scale <= win[1]] + other
            for before, shift in ((0, 0), (1, 0), (57, 0), (0, 1), (0, 2), (3, 3)):
                got, want = draw(win, scale, [b[:5] for b in boxes], before, shift), wanted(win, scale, boxes)
                assert (got == want).all(), (win, scale, width, before, shift, np.argwhere(got != want)[:5])
                count += 1
print(count, "pictures drawn, every pixel right")
if len(sys.argv) > 1:
    win, s = (1920, 1009), 2
    a = draw(win, s, [b[:5] for b in scene(960, 191, 7, 1, 2, 81, 12)])
    Image.fromarray(a).save(sys.argv[1])
