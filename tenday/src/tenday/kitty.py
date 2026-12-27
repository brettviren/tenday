"""Talk to a terminal that has the kitty graphics protocol.

See https://sw.kovidgoyal.net/kitty/graphics-protocol/
"""

import base64
import fcntl
import os
import re
import select
import struct
import termios
import time
import tty
from dataclasses import dataclass

CHUNK = 4096  # the most base64 bytes the protocol allows in one escape code

# Ask for the background colour and whether graphics work. Every terminal answers the
# last question, its device attributes, so that reply marks the end of the others.
QUERY = b"\x1b]11;?\x1b\\" + b"\x1b_Gi=31,s=1,v=1,a=q,t=d,f=24;AAAA\x1b\\" + b"\x1b[c"
QUERY_DONE = re.compile(rb"\x1b\[\?[\d;]*c")


@dataclass(frozen=True)
class Grid:
    """Terminal width in cells and the size of a cell in pixels."""

    columns: int
    cell_width: int
    cell_height: int


@dataclass(frozen=True)
class Terminal:
    graphics: bool
    dark: bool


def grid(fd: int) -> Grid:
    rows, columns, xpixel, ypixel = struct.unpack("HHHH", fcntl.ioctl(fd, termios.TIOCGWINSZ, bytes(8)))
    if not (rows and columns and xpixel and ypixel):
        return Grid(columns or 80, 10, 20)
    return Grid(columns, xpixel // columns, ypixel // rows)


def parse_replies(replies: bytes) -> Terminal:
    dark = True
    color = re.search(rb"\x1b\]11;rgba?:([\da-fA-F]+)/([\da-fA-F]+)/([\da-fA-F]+)", replies)
    if color:
        red, green, blue = (int(c, 16) / (16 ** len(c) - 1) for c in color.groups())
        dark = 0.299 * red + 0.587 * green + 0.114 * blue < 0.5
    return Terminal(b"\x1b_Gi=31;OK" in replies, dark)


def probe(timeout: float = 2) -> Terminal:
    """Ask the controlling terminal what it can do."""
    try:
        fd = os.open("/dev/tty", os.O_RDWR | os.O_NOCTTY)
    except OSError:
        return Terminal(False, True)
    try:
        saved = termios.tcgetattr(fd)
        try:
            tty.setcbreak(fd, termios.TCSANOW)
            os.write(fd, QUERY)
            replies, deadline = b"", time.monotonic() + timeout
            while not QUERY_DONE.search(replies):
                if not select.select([fd], [], [], max(0, deadline - time.monotonic()))[0]:
                    break
                replies += os.read(fd, 4096)
        finally:
            termios.tcsetattr(fd, termios.TCSANOW, saved)
    finally:
        os.close(fd)
    return parse_replies(replies)


def encode_png(png: bytes, columns: int, rows: int) -> bytes:
    """Escape codes that show a PNG at the cursor, over exactly this many cells."""
    data = base64.standard_b64encode(png)
    chunks = [data[i : i + CHUNK] for i in range(0, len(data), CHUNK)]
    out = []
    for i, chunk in enumerate(chunks):
        keys = f"a=T,f=100,q=2,c={columns},r={rows}," if i == 0 else ""
        more = int(i < len(chunks) - 1)
        out.append(f"\x1b_G{keys}m={more};".encode() + chunk + b"\x1b\\")
    return b"".join(out)
