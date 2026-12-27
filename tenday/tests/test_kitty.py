import base64
import re

from tenday import kitty


def test_encode_png_in_chunks():
    png = bytes(range(256)) * 40
    codes = re.findall(rb"\x1b_G([^;]*);([^\x1b]*)\x1b\\", kitty.encode_png(png, 100, 12))
    keys = [k.decode() for k, _ in codes]
    assert keys == ["a=T,f=100,q=2,c=100,r=12,m=1", "m=1", "m=1", "m=0"]
    assert all(len(data) <= kitty.CHUNK for _, data in codes)
    assert base64.b64decode(b"".join(data for _, data in codes)) == png


def test_parse_replies():
    ok, end = b"\x1b_Gi=31;OK\x1b\\", b"\x1b[?62;c"
    light = b"\x1b]11;rgb:ffff/fafa/f0f0\x1b\\"
    dark = b"\x1b]11;rgb:10/18/1d\x07"
    assert kitty.parse_replies(light + ok + end) == kitty.Terminal(graphics=True, dark=False)
    assert kitty.parse_replies(dark + ok + end) == kitty.Terminal(graphics=True, dark=True)
    assert kitty.parse_replies(end) == kitty.Terminal(graphics=False, dark=True)
