"""Exercise the production shader with desktop Skia (pip install skia-python)."""
from pathlib import Path
import numpy as np
import skia

source = Path(__file__).resolve().parents[2] / 'TMessagesProj/src/main/res/raw/liquid_glass_shader.agsl'
builder = skia.RuntimeShaderBuilder(skia.RuntimeEffect.MakeForShader(source.read_text()))
w, h = 160, 96
y, x = np.indices((h, w))
pixels = np.stack(((x % 16) * 15, (y % 16) * 15, x, np.full_like(x, 255)), axis=-1).astype(np.uint8)
image = skia.Image.fromarray(pixels)
builder.setChild('img', image.makeShader())
for name, value in {'size': [w/2,h/2], 'center': [w/2,h/2],
                    'radius': [16]*4, 'thickness': 8., 'refract_index': 1.4,
                    'refract_intensity': .4, 'foreground_color_premultiplied': [.1,0,0,.1]}.items():
    builder.setUniform(name, value)

def frame(pressure, transition, point):
    builder.setUniform('touch_point', point)
    builder.setUniform('motion', [2*p-1 for p in point])
    builder.setUniform('pressure', pressure)
    builder.setUniform('transition_strain', transition)
    out = skia.Surface(w, h)
    out.getCanvas().drawPaint(skia.Paint(Shader=builder.makeShader()))
    return out.makeImageSnapshot().toarray()

rest = frame(0., 0., [.5,.5])
left = frame(1., 0., [.05,.5])
right = frame(1., 0., [.95,.5])
opening = frame(0., 1., [.5,.5])
assert np.any(left != right)
assert np.any(opening != rest)
assert np.array_equal(left[42:54,72:88], rest[42:54,72:88])
assert np.array_equal(frame(0., 0., [.95,.5]), rest)
# Outside the rounded shape must be transparent, including the rest state.
# Previously the SDF was clamped to <= 0 before masking: these corners leaked.
for rendered in (rest, left, right, opening):
    assert rendered[0, 0, 3] == 0
    assert rendered[0, -1, 3] == 0
    assert rendered[-1, 0, 3] == 0
    assert rendered[-1, -1, 3] == 0
assert rest[h//2, w//2, 3] == 255
print('PASS production shader raster: directional response, opening geometry, stable center and release')
