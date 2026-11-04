"""Bridge a legacy Android terminal to the browser's Kitty graphics PTY.
Only isolated bare Escape is normalized; CSI/OSC/APC, UTF-8 and Alt keys pass through.
"""
import errno, fcntl, os, pty, select, signal, subprocess, sys, termios, time, tty
if not os.isatty(0) or not os.isatty(1):
    raise SystemExit('Local browser needs an interactive terminal')
master, slave = pty.openpty()
original = termios.tcgetattr(0)
child_env = os.environ.copy()
child_env.pop('LD_PRELOAD', None)
def resize(*_):
    size = fcntl.ioctl(0, termios.TIOCGWINSZ, b'\0' * 8)
    fcntl.ioctl(master, termios.TIOCSWINSZ, size)
resize()
def child_setup():
    os.setsid()
    fcntl.ioctl(slave, termios.TIOCSCTTY, 0)
child = subprocess.Popen(sys.argv[1:], stdin=slave, stdout=slave, stderr=slave,
                         env=child_env, preexec_fn=child_setup)
os.close(slave)
signal.signal(signal.SIGWINCH, resize)
def stop(signum, _):
    try: child.send_signal(signum)
    except ProcessLookupError: pass
for sig in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP): signal.signal(sig, stop)
def write_all(fd, data):
    view = memoryview(data)
    while view:
        try: count = os.write(fd, view)
        except InterruptedError: continue
        view = view[count:]
pending_escape = None
try:
    tty.setraw(0)
    while child.poll() is None:
        timeout = None if pending_escape is None else max(0, pending_escape - time.monotonic())
        ready, _, _ = select.select([0, master], [], [], timeout)
        if master in ready:
            try: data = os.read(master, 262144)
            except OSError as exc:
                if exc.errno == errno.EIO: break
                raise
            if not data: break
            write_all(1, data)
        if 0 in ready:
            data = os.read(0, 65536)
            if not data: break
            if pending_escape is not None:
                data = b'\x1b' + data
                pending_escape = None
            if data.endswith(b'\x1b'):
                data = data[:-1]
                pending_escape = time.monotonic() + 0.035
            if data: write_all(master, data)
        if pending_escape is not None and time.monotonic() >= pending_escape:
            write_all(master, b'\x1b[27;1:1u\x1b[27;1:3u')
            pending_escape = None
finally:
    try: termios.tcsetattr(0, termios.TCSADRAIN, original)
    except OSError: pass
    os.close(master)
    if child.poll() is None:
        child.send_signal(signal.SIGHUP)
    try: child.wait(timeout=3)
    except subprocess.TimeoutExpired:
        child.terminate()
        try: child.wait(timeout=3)
        except subprocess.TimeoutExpired:
            child.kill()
            child.wait()
raise SystemExit(child.returncode or 0)
