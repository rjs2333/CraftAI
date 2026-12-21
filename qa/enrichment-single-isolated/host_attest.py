"""One trusted outer-only read of the already-created pre-game process via the host's procfs."""
from pathlib import Path
import os
import re
import sys
import time

NS=("pid","mnt","net","ipc","uts")
SCRIPT=b"/observer/qa/enrichment-single-isolated/inside.py"
ZERO=("CapInh","CapPrm","CapEff","CapBnd","CapAmb")
CAPTURE_MAX=256*1024


def need(v):
    if not v: raise ValueError("boundary_rejected")


def limited(path,cap=CAPTURE_MAX):
    with path.open("rb") as fp:
        data=fp.read(cap+1)
    need(len(data)<=cap)
    return data


def identity(p):
    _,_,data=limited(p/"stat",8192).rpartition(b") ")
    text=data.split()
    return int(text[1]),int(text[19])


def descendant(view,leader,pid):
    seen=set()
    while pid!=leader and 1<pid and len(seen)<20 and pid not in seen:
        seen.add(pid)
        pid=identity(view/str(pid))[0]
    return pid==leader


def children(view,pid):
    p=view/str(pid)/"task"/str(pid)/"children"
    return [int(x) for x in limited(p,8192).split()]


def walk(view,leader):
    q=[leader]; seen=set()
    while q and len(seen)<48:
        pid=q.pop(0)
        if pid in seen: continue
        seen.add(pid)
        yield pid
        try: q.extend(children(view,pid))
        except (OSError,ValueError): continue


def fields(raw):
    out={}
    for row in raw.decode("ascii").splitlines():
        key,_,value=row.partition(":")
        if key in (*ZERO,"Uid","Gid","NoNewPrivs","NSpid"):
            need(key not in out)
            out[key]=value.split()
    return out


def mount_policies(raw):
    out={}
    for row in raw.decode("ascii").splitlines():
        lhs,sep,rhs=row.partition(" - ")
        a,b=lhs.split(),rhs.split()
        need(sep and len(a)>=6 and len(b)>=3 and a[4] not in out)
        out[a[4]]=(set(a[5].split(",")),b[0])
    return out


def verify_policy(status,mounts,nss,outer,dev,ipv6,ipv4_routes,uid,gid):
    info=fields(status)
    need(all(info.get(k)==["0000000000000000"] for k in ZERO))
    need(info.get("Uid")==[str(uid)]*4 and info.get("Gid")==[str(gid)]*4 and info.get("NoNewPrivs")==["1"]
         and info.get("NSpid",[])[-1:]==["1"])
    need(len(nss)==len(outer)==len(NS) and all(a!=b for a,b in zip(nss,outer,strict=True)))
    need([x.partition(b":")[0].strip() for x in dev.splitlines()[2:]]==[b"lo"])
    need(all(x.split()[0:1]==[b"00000000000000000000000000000001"] and x.split()[-1:]==[b"lo"]
             for x in ipv6.splitlines()))
    need(all(r.split()[:2]==[b"lo",b"0000007F"] for r in ipv4_routes.splitlines()[1:]))
    m=mount_policies(mounts)
    mandatory={"/","/usr","/observer","/jdk21","/jdk25","/bridge","/work","/proc","/tmp",
               "/dev/shm","/dev/null","/dev/zero","/dev/urandom"}
    need(mandatory <= set(m) <= mandatory|{"/etc/fonts"})
    need(all({"ro","nosuid","nodev"}<=m[x][0] for x in (
        "/usr","/observer","/jdk21","/jdk25","/bridge","/proc")))
    if "/etc/fonts" in m: need({"ro","nosuid","nodev"}<=m["/etc/fonts"][0])
    need({"rw","nosuid","nodev"}<=m["/work"][0])
    need({"ro","nosuid","nodev"}<=m["/"][0] and m["/proc"][1]=="proc" and all(m[x][1]=="tmpfs" for x in ("/tmp","/dev/shm")))
    need(all({"nosuid","nodev","noexec"}<=m[x][0] for x in ("/tmp","/dev/shm")))


def same(a,b):
    sa,sb=os.stat(a),os.stat(b)
    return (sa.st_dev,sa.st_ino)==(sb.st_dev,sb.st_ino)


def target(proc,paths,host,uid,gid,run,fd):
    cmd=limited(proc/"cmdline",8192).split(b"\0")
    if len(cmd)!=11 or cmd[:4]!=[b"/usr/bin/python3",b"-IB",SCRIPT,run.encode()] or cmd[-1]!=b"":
        return False
    # Wait before accepting a process still in the privilege-transition code.
    start=identity(proc)
    nss=[os.readlink(proc/"ns"/key) for key in NS]
    verify_policy(limited(proc/"status"),limited(proc/"mountinfo"),nss,host,
                  limited(proc/"net/dev",8192),limited(proc/"net/if_inet6",8192),limited(proc/"net/route",8192),uid,gid)
    expected_env={b"PATH=/jdk21/bin:/usr/bin:/usr/sbin",b"LANG=C.UTF-8",b"HOME=/work"}
    need(set(limited(proc/"environ",8192).rstrip(b"\0").split(b"\0"))==expected_env)
    need(not (proc/"fd"/fd).is_symlink())
    root=proc/"root"
    for path,source in paths.items():
        need(same(root/path,source))
    need(same(proc/"cwd",paths[""]) and start==identity(proc))
    return True


def attest(leader,run,uid,gid,enclosure,work,fifo,source,j21,j25,fd):
    need(os.geteuid()==0 and re.fullmatch("[a-f0-9]{16}",run) and re.fullmatch("[1-9][0-9]{0,6}",fd))
    leader,uid,gid=map(int,(leader,uid,gid))
    need(leader>1 and uid>0 and gid>0)
    view=Path("/proc")
    host=[os.readlink(view/"self/ns"/key) for key in NS]
    initial=identity(view/str(leader))
    paths={"":enclosure,"work":work,"bridge":fifo,"observer":source,"jdk21":j21,"jdk25":j25,"usr":"/usr"}
    if Path("/etc/fonts").is_dir(): paths["etc/fonts"]="/etc/fonts"
    until=time.monotonic()+18
    while time.monotonic()<until:
        for pid in walk(view,leader):
            try:
                if (pid!=leader and descendant(view,leader,pid) and target(view/str(pid),paths,host,uid,gid,run,fd)
                        and descendant(view,leader,pid) and identity(view/str(leader))==initial):
                    return
            except (OSError,ValueError,IndexError):
                continue
        time.sleep(.05)
    raise ValueError("boundary_unverified")


if __name__=="__main__":
    try:
        need(len(sys.argv)==12)
        attest(*sys.argv[1:])
    except Exception: raise SystemExit(1) from None
    print("BOUNDARY_READY "+sys.argv[2])
