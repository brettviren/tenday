import fcntl
import os
import pty
import struct
import sys
import termios
import xml.etree.ElementTree as ET

import pytest
from click.testing import CliRunner

from tenday import openmeteo
from tenday.cli import main

PNG = b"\x89PNG"


def run(*args, env=None):
    return CliRunner().invoke(main, args, env=env)


def test_help_without_arguments():
    for args in ([], ["show"], ["find"]):
        assert "Usage:" in run(*args).output


def test_show_writes_a_png(service, tmp_path):
    path = tmp_path / "out.png"
    result = run("show", "Paris,", "tx", "-d", "3", "-g", "0", "--no-icons", "-o", str(path))
    assert result.exit_code == 0, result.output
    assert path.read_bytes().startswith(PNG)
    assert "Paris, Texas, United States" in result.stderr
    assert service[-1]["latitude"] == "33.66"


def test_show_writes_an_svg(service, tmp_path):
    path = tmp_path / "out.SVG"
    result = run("show", "Paris", "-w", "80", "-t", "dark", "-o", str(path))
    assert result.exit_code == 0, result.output
    root = ET.parse(path).getroot()
    assert (root.tag, root.get("width")) == ("{http://www.w3.org/2000/svg}svg", "800")
    assert "var(--" not in path.read_text()


def test_publish_moves_the_credit_into_the_picture(service, tmp_path):
    path = tmp_path / "out.svg"
    for options, in_picture in ([], False), (["--publish"], True):
        result = run("show", "Paris", "-o", str(path), *options)
        assert result.exit_code == 0, result.output
        assert (openmeteo.CREDIT in path.read_text()) == in_picture
        assert (openmeteo.CREDIT in result.stderr) != in_picture
        assert result.stderr.startswith("Paris, ") and result.stderr.endswith("\n")


@pytest.mark.parametrize("name", ["out.jpg", "out", ".svg"])
def test_other_file_types_are_refused_first(service, tmp_path, name):
    result = run("show", "Paris", "-o", str(tmp_path / name))
    assert result.exit_code == 2
    assert "must end in .png or .svg" in result.output
    assert not service and not (tmp_path / name).exists()


def test_png_to_stdout_is_clean(service):
    assert run("show", "Paris", "-o", "-").stdout_bytes.startswith(PNG)


def test_defaults_from_environment(service):
    result = run("show", "-o", "-", env={"TENDAY_SHOW_PLACE": "Paris, France", "TENDAY_SHOW_UNITS": "metric"})
    assert ":00" in result.stderr
    assert "Paris, Île-de-France, France" in result.stderr


def test_forecast_is_reused_whatever_the_options(service):
    for options in ([], ["-d", "2"], ["-u", "metric", "-g", "0"]):
        assert run("show", "Paris", "-o", "-", *options).exit_code == 0
    assert run("show", "48.85,2.35", "-o", "-").exit_code == 0
    assert run("show", "Paris, TX", "-o", "-").exit_code == 0
    assert [q["latitude"] for q in service if "latitude" in q] == ["48.85", "33.66"]


def test_recache_fetches_everything_again(service):
    for options in ([], [], ["--recache"], []):
        assert run("show", "Paris", "-o", "-", *options).exit_code == 0
    assert ["name" in q for q in service] == [True, False, True, False]
    run("find", "Paris")
    assert len(service) == 4
    run("find", "Paris", "--recache")
    assert len(service) == 5


def test_coordinates_skip_the_search(service):
    assert run("show", "-o", "-", "--", "-33.9,151.2").exit_code == 0
    assert [q["latitude"] for q in service] == ["-33.9"]


@pytest.mark.parametrize("args, message", [
    (["show", "-d", "3"], "Give a PLACE"),
    (["show", "Paris"], "not a terminal"),
    (["show", "Paris", "-d", "11"], "1<=x<=10"),
    (["show", "Paris", "-g", "6"], "0<=x<=5"),
    (["show", "Nowhere", "-o", "-"], "No place matches 'Nowhere'"),
    (["show", "Paris, Spain", "-o", "-"], "No place matches"),
    (["show", "1,2", "-o", "-"], "No such luck"),
    (["show", "91,2", "-o", "-"], "not a valid latitude"),
])
def test_errors(service, args, message):
    result = run(*args)
    assert result.exit_code != 0
    assert message in result.output


def test_unreachable_service(monkeypatch):
    monkeypatch.setattr(openmeteo, "GEOCODE_URL", "http://127.0.0.1:1/search")
    assert "Couldn't reach Open-Meteo" in run("find", "Paris").output


def test_find_lists_towns_first(service):
    lines = run("find", "Paris").output.splitlines()
    assert [line.split(maxsplit=1)[1].split(",")[0] for line in lines] == ["Paris", "Paris", "Paris Airport"]


RUN = """
import sys
from tenday import cli, openmeteo
openmeteo.GEOCODE_URL, openmeteo.FORECAST_URL = sys.argv[1:3]
cli.main(sys.argv[3:])
"""


@pytest.mark.filterwarnings("ignore:.*forkpty")  # harmless, as the child execs at once
@pytest.mark.parametrize("graphics", [True, False])
def test_show_in_a_terminal(service, graphics):
    """Run in a pseudo-terminal, playing the part of the terminal."""
    urls = [openmeteo.GEOCODE_URL, openmeteo.FORECAST_URL]
    command = [sys.executable, "-c", RUN, *urls, "show", "Paris", "-g", "1"]
    pid, fd = pty.fork()
    if pid == 0:
        os.execv(sys.executable, command)
    fcntl.ioctl(fd, termios.TIOCSWINSZ, struct.pack("HHHH", 50, 80, 800, 1000))
    output, answered = b"", False
    while True:
        try:
            data = os.read(fd, 65536)
        except OSError:  # the child closed its end
            break
        if not data:
            break
        output += data
        if not answered and b"\x1b[c" in output:
            os.write(fd, (b"\x1b_Gi=31;OK\x1b\\" if graphics else b"") + b"\x1b[?62;c")
            answered = True
    status = os.waitstatus_to_exitcode(os.waitpid(pid, 0)[1])
    os.close(fd)
    assert (b"a=T,f=100,q=2,c=79,r=16," in output) == graphics
    assert (status == 0) == graphics
