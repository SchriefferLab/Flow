"""Use only with Probe and the phone's USB interface address."""
import socket,sys,base64
auth=base64.b64encode(b"flow:localTestOnly")
with socket.create_connection((sys.argv[1],7897),3) as sock:
    sock.sendall(b"CONNECT example.invalid:443 HTTP/1.1\r\nHost: example.invalid:443\r\nProxy-Authorization: Basic "+auth+b"\r\n\r\n")
    f=sock.makefile('rb')
    assert b"200" in f.readline()
    while f.readline().strip(): pass
    sock.sendall(b"ping\r\n")
    assert f.readline().strip()==b"Flow-USB-ok"
    print("USB round trip passed")
