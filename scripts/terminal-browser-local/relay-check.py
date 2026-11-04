import os,pty,subprocess,time,select,sys,signal,fcntl,termios,struct,json
from pathlib import Path
base=Path(__file__).resolve().parent
master,slave=pty.openpty();fcntl.ioctl(slave,termios.TIOCSWINSZ,struct.pack('HHHH',32,90,720,576))
code="""import os,tty,signal,fcntl,termios
tty.setraw(0)
signal.signal(signal.SIGWINCH,lambda *_:os.write(1,b'RESIZE:'+fcntl.ioctl(0,termios.TIOCGWINSZ,bytes(8)).hex().encode()+bytes([10])))
os.write(1,b'READY'+bytes([10]))
while True:
 d=os.read(0,4096)
 if not d:break
 os.write(1,b'RX:'+d.hex().encode()+bytes([10]))
"""
p=subprocess.Popen([sys.executable,str(base/'legacy-tty.py'),sys.executable.replace('com.termux','com.termyx'),'-c',code],stdin=slave,stdout=slave,stderr=slave,start_new_session=True);os.close(slave)
def read_for(sec):
 end=time.monotonic()+sec;out=bytearray()
 while time.monotonic()<end:
  if select.select([master],[],[],max(0,end-time.monotonic()))[0]:
   try:out.extend(os.read(master,65536))
   except OSError:break
 return bytes(out)
initial=read_for(1);assert b'READY\n' in initial,initial
results={}
for label,raw,expected in [('utf8','é你'.encode(),'é你'.encode()),('alt',b'\x1ba',b'\x1ba'),('csi',b'\x1b[A',b'\x1b[A'),('esc',b'\x1b',b'\x1b[27;1:1u\x1b[27;1:3u')]:
 os.write(master,raw);out=read_for(.2);seen=b''.join(bytes.fromhex(x[3:].decode()) for x in out.splitlines() if x.startswith(b'RX:'));assert seen==expected,(label,out,expected);results[label]=True
fcntl.ioctl(master,termios.TIOCSWINSZ,struct.pack('HHHH',40,100,800,720));p.send_signal(signal.SIGWINCH);out=read_for(.2);assert b'RESIZE:' in out;results['resize']=True
p.send_signal(signal.SIGTERM);p.wait(timeout=3);results['signal_cleanup']=True
os.close(master);print(json.dumps(results))
