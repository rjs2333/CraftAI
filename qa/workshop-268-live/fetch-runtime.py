#!/usr/bin/env python3
"""Fetch only the fixed public workshop runtime assets, with bounded same-byte publisher alternatives."""
from argparse import ArgumentParser
from contextlib import redirect_stdout
from dataclasses import dataclass
from hashlib import file_digest,sha256
from io import StringIO
from pathlib import Path
import os
import re
import subprocess
import tempfile
import time
from urllib.parse import urlsplit
from unittest.mock import patch

HERE=Path(__file__).resolve().parent
CF="mediafilez.forgecdn.net"
CURSE="www.cursemaven.com"
MODRINTH="cdn.modrinth.com"
ASSET="release-assets.githubusercontent.com"
HMC="https://github.com/headlesshq/headlessmc/releases/download/3.0.0-RC9/headlessmc.jar"
HMC_API="https://api.github.com/repos/headlesshq/headlessmc/releases/assets/754947390"
MEK="https://cdn.modrinth.com/data/Ce6I4WUE/versions/5KzzycBT/Mekanism-1.21.1-10.7.19.85.jar"
MEK_CF="https://mediafilez.forgecdn.net/files/7904/58/Mekanism-1.21.1-10.7.19.85.jar"
GECKO_CF="https://www.cursemaven.com/curse/maven/geckolib-388172/9939003/geckolib-388172-9939003.jar"
GECKO="https://cdn.modrinth.com/data/8BmcQJ2H/versions/k7D9pAsm/geckolib-neoforge-1.21.1-4.9.6.jar"
CURIOS="https://cdn.modrinth.com/data/vvuO3ImH/versions/8lywiRts/curios-neoforge-9.6.1%2B1.21.1.jar"

@dataclass(frozen=True)
class Source:
    tag:str
    url:str
    hosts:frozenset[str]
    asset_accept:bool=False

@dataclass(frozen=True)
class Pin:
    tag:str
    name:str
    exact_bytes:int
    digest:str
    sources:tuple[Source,...]

# Only resolve/connect/empty reply/receive failures and well-defined HTTP
# availability statuses may change routes. TLS, local IO and unknown curl do not.
NET_CODES=frozenset({6,7,52,56})
RETRYABLE_HTTP=frozenset({"408","429","500","502","503","504"})
ALTERNATE_HTTP=RETRYABLE_HTTP|{"403","404","410"}

TAGS=("powah","cloth","guideme","ars","curios","gecko","ae2","mek")
EXACT={
    "Powah-6.2.10.jar":("powah",2737991,8011715),
    "cloth-config-15.0.140-neoforge.jar":("cloth",1163890,5729127),
    "guideme-21.1.22.jar":("guideme",9332340,9366366),
    "ars_nouveau-1.21.1-5.14.0.jar":("ars",19964709,9924713),
    "curios-neoforge-9.6.1-1.21.1.jar":("curios",411934,9806453),
    "geckolib-neoforge-1.21.1-4.9.6.jar":("gecko",639024,9939003),
    "appliedenergistics2-19.2.20.jar":("ae2",8242323,9676922),
    "Mekanism-1.21.1-10.7.19.85.jar":("mek",11976009,7904058),
}
HMC_PIN=Pin("hmc","headlessmc.jar",35857974,"a343a7c51e48c566a5cd408bd0012ddf091ea105ecc31daff00af600d3a7218a",
            (Source("github_release",HMC,frozenset({"github.com",ASSET})),
             Source("github_asset_api",HMC_API,frozenset({"api.github.com",ASSET}),True)))

class Rejection(Exception):
    def __init__(self,kind,status="000",transient=False):
        self.kind=kind
        self.status=status
        self.transient=transient

def need(ok,kind):
    if not ok:raise Rejection(kind)

def pins():
    out=[]
    for line in (HERE/"official-mods.tsv").read_text().splitlines():
        cols=line.split("\t")
        need(len(cols)==3,"MANIFEST")
        name,digest,url=cols
        need(name in EXACT and re.fullmatch(r"[a-f0-9]{64}",digest),"MANIFEST")
        tag,num,fileid=EXACT[name]
        absolute=f"https://{CF}/files/{fileid//1000}/{fileid%1000}/{name}"
        if tag=="mek":
            need(url==MEK and absolute==MEK_CF,"MANIFEST")
            sources=(Source("modrinth_publisher",MEK,frozenset({MODRINTH})),Source("curse_file",MEK_CF,frozenset({CF})))
        elif tag=="gecko":
            need(url==GECKO,"MANIFEST")
            sources=(Source("modrinth_publisher",GECKO,frozenset({MODRINTH})),Source("cursemaven_exact",GECKO_CF,frozenset({CURSE})))
        elif tag=="curios":
            need(url==CURIOS,"MANIFEST")
            sources=(Source("modrinth_publisher",CURIOS,frozenset({MODRINTH})),Source("curse_file",absolute,frozenset({CF})))
        else:
            need(url==absolute,"MANIFEST")
            sources=(Source("curse_file",absolute,frozenset({CF})),)
        out.append(Pin(tag,name,num,digest,sources))
    need(tuple(p.tag for p in out)==TAGS,"MANIFEST")
    return out

def valid(url,source):
    if len(url)>8192 or any(ord(c)<=32 or ord(c)>=127 for c in url):return False
    try:
        p=urlsplit(url)
        return (p.scheme=="https" and p.hostname in source.hosts and not p.username and not p.password
                and p.port in (None,443) and not p.fragment and p.path.startswith("/"))
    except ValueError:
        return False

def transfer(source,path,cap,deadline):
    url=source.url
    for hop in range(5):
        need(valid(url,source),"REDIRECT_HOST")
        left=deadline-time.monotonic()
        if left<=1:raise Rejection("TIMEOUT",transient=True)
        limit=max(1,min(58,left-0.2))
        accept=["--header","Accept: application/octet-stream"] if hop==0 and source.asset_accept else []
        try:
            p=subprocess.run([
                "curl","--disable","--silent","--show-error","--fail","--proto","=https",*accept,
                "--connect-timeout","15","--max-time",str(round(limit,2)),
                "--max-filesize",str(cap),"-o",str(path),
                "--write-out","%{http_code}\\t%{redirect_url}","--",url
            ],capture_output=True,text=True,check=False,timeout=limit+0.2)
        except subprocess.TimeoutExpired:
            raise Rejection("TIMEOUT",transient=True) from None
        # Never publish a response body, stderr or a signed redirect query.
        fields=p.stdout.split("\t",1)
        receipt=len(fields)==2 and re.fullmatch(r"[0-9]{3}",fields[0])
        code=fields[0] if receipt else "000"
        if p.returncode:
            if p.returncode in (23,26):raise Rejection("LOCAL_IO",code)
            if p.returncode in (51,60):raise Rejection("TLS_VERIFY",code)
            if p.returncode==63:raise Rejection("SIZE",code)
            if p.returncode==22:
                if not receipt or not re.fullmatch(r"[45][0-9]{2}",code):
                    raise Rejection("RECEIPT",code)
                raise Rejection("HTTP",code,code in RETRYABLE_HTTP)
            if p.returncode==28:raise Rejection("TIMEOUT",code,True)
            if p.returncode in NET_CODES:raise Rejection("TRANSPORT",code,True)
            raise Rejection("CURL",code)
        need(receipt,"RECEIPT")
        redirect=fields[1]
        if code in {"301","302","303","307","308"}:
            need(hop<4 and valid(redirect,source),"REDIRECT_HOST")
            url=redirect
            continue
        if code!="200":raise Rejection("HTTP",code)
        return hop
    raise Rejection("REDIRECT_HOST")

def acquire(pin,dest,fetch=transfer):
    need(not dest.exists() and not dest.is_symlink(),"OUTPUT")
    fd,name=tempfile.mkstemp(prefix=".pinned-",dir=dest.parent)
    os.close(fd)
    part=Path(name)
    try:
        end=time.monotonic()+120
        for source in pin.sources:
            for attempt in (1,2):
                # Do not accept previous-attempt bytes if a later response has no body.
                part.write_bytes(b"")
                try:redirects=fetch(source,part,pin.exact_bytes,end)
                except Rejection as error:
                    print(f"PIN_FAIL {pin.tag} {source.tag} {error.kind} http={error.status} attempt={attempt}",flush=True)
                    switchable=error.kind in {"TIMEOUT","TRANSPORT"} or (
                        error.kind=="HTTP" and error.status in ALTERNATE_HTTP)
                    # Unknown failures, certificate checks and local IO are not source failures.
                    if not switchable:raise
                    if error.transient and attempt==1 and end-time.monotonic()>4:
                        continue
                    break
                if not part.is_file() or part.is_symlink() or part.stat().st_size!=pin.exact_bytes:
                    print(f"PIN_FAIL {pin.tag} {source.tag} SIZE http=200 attempt={attempt}",flush=True)
                    raise Rejection("SIZE","200")
                with part.open("rb") as f:
                    matched=file_digest(f,"sha256").hexdigest()==pin.digest
                if not matched:
                    print(f"PIN_FAIL {pin.tag} {source.tag} DIGEST http=200 attempt={attempt}",flush=True)
                    raise Rejection("DIGEST","200")
                os.link(part,dest)  # same filesystem, no overwrite
                print(f"PIN_OK {pin.tag} {source.tag} bytes={pin.exact_bytes} redirects={redirects} sha256={pin.digest}",flush=True)
                return
        raise Rejection("UNAVAILABLE")
    finally:
        part.unlink(missing_ok=True)

def check_self():
    ps=pins()
    assert len(ps)==8 and {p.tag for p in ps if len(p.sources)==2}=={"curios","gecko","mek"}
    assert len(HMC_PIN.sources)==2 and HMC_PIN.sources[1].asset_accept
    cf_curios=next(p for p in ps if p.tag=="curios").sources[1]
    assert cf_curios.url=="https://mediafilez.forgecdn.net/files/9806/453/curios-neoforge-9.6.1-1.21.1.jar"
    assert cf_curios.hosts==frozenset({CF})
    assert valid(HMC_API,HMC_PIN.sources[1]) and not valid(HMC_API,HMC_PIN.sources[0])
    assert valid(HMC,HMC_PIN.sources[0])
    assert valid("https://release-assets.githubusercontent.com/path?expiring=1",HMC_PIN.sources[0])
    assert not valid("https://someone.invalid/download",HMC_PIN.sources[0])
    assert not valid("https://github.com@someone.invalid/x",HMC_PIN.sources[0])
    assert not valid("http://github.com/x",HMC_PIN.sources[0])
    for source in ps[-1].sources:
        for p in ps[:-1]:
            for other in p.sources:assert source.url!=other.url
    valid_bytes=b"exact test bytes"
    good=Pin("test","test.jar",len(valid_bytes),sha256(valid_bytes).hexdigest(),ps[-1].sources)
    events=[]
    def fallback(src,path,cap,deadline):
        events.append(src.tag)
        if len(events)==1:raise Rejection("HTTP","403")
        path.write_bytes(valid_bytes)
        return 0
    def corrupt(src,path,cap,deadline):
        events.append(src.tag)
        path.write_bytes(b"X"*cap)
        return 0
    def broken(src,path,cap,deadline):
        events.append(src.tag)
        raise Rejection("TIMEOUT","000",True)
    with tempfile.TemporaryDirectory() as tmp:
        d=Path(tmp)
        # The rejection happens on the first returned Location, without a second curl.
        fake=subprocess.CompletedProcess([],0,stdout="302\thttps://not-an-allowed-domain.invalid/signed",stderr="")
        with patch.object(subprocess,"run",return_value=fake) as wire:
            try:transfer(HMC_PIN.sources[0],d/"redirect.jar",HMC_PIN.exact_bytes,time.monotonic()+15)
            except Rejection as e:assert e.kind=="REDIRECT_HOST" and wire.call_count==1
            else:raise AssertionError("disallowed redirect was followed")
        acquire(good,d/"accepted.jar",fallback)
        assert (d/"accepted.jar").read_bytes()==valid_bytes and events==["modrinth_publisher","curse_file"]
        for case,detail,n in [(corrupt,"DIGEST",1),(broken,"UNAVAILABLE",4)]:
            events.clear()
            p=d/(detail+".jar")
            try:
                acquire(good,p,case)
            except Rejection as e:
                assert e.kind==detail and len(events)==n and not p.exists()
            else:raise AssertionError("failed request promoted")
        terminal=[
            (23,"200\t","LOCAL_IO"), (26,"","LOCAL_IO"), (60,"000\t","TLS_VERIFY"),
            (35,"000\t","CURL"), (127,"000\t","CURL"), (127,"nonsense","CURL"),
            (22,"401\t","HTTP"), (22,"407\t","HTTP"), (22,"unknown","RECEIPT"),
        ]
        for i,(rc,output,kind) in enumerate(terminal):
            def bad_wire(argv,**kwargs):
                Path(argv[argv.index("-o")+1]).write_bytes(b"partial")
                return subprocess.CompletedProcess(argv,rc,stdout=output,stderr="must_not_escape")
            p=d/f"rejected-{i}.jar"
            printed=StringIO()
            with patch.object(subprocess,"run",side_effect=bad_wire) as wire, redirect_stdout(printed):
                try:acquire(good,p)
                except Rejection as error:assert error.kind==kind
                else:raise AssertionError("terminal curl failure promoted")
            assert wire.call_count==1 and wire.call_args.args[0][-1]==good.sources[0].url
            assert not p.exists() and not list(d.glob(".pinned-*"))
            assert "must_not_escape" not in printed.getvalue() and "PIN_OK" not in printed.getvalue()
        # Actual curl-code parsing, not a preclassified exception: one known network
        # class retries exactly once, then the verified alternate may supply the byte pin.
        calls=[]
        def unstable_wire(argv,**kwargs):
            calls.append(argv[-1])
            if len(calls)<=2:
                return subprocess.CompletedProcess(argv,6,stdout="000\t",stderr="")
            Path(argv[argv.index("-o")+1]).write_bytes(valid_bytes)
            return subprocess.CompletedProcess(argv,0,stdout="200\t",stderr="")
        p=d/"after-transport.jar"
        with patch.object(subprocess,"run",side_effect=unstable_wire), redirect_stdout(StringIO()):
            acquire(good,p)
        assert calls==[good.sources[0].url,good.sources[0].url,good.sources[1].url]
        assert p.read_bytes()==valid_bytes and not list(d.glob(".pinned-*"))
        calls.clear()
        def stale_wire(argv,**kwargs):
            calls.append(argv[-1])
            if len(calls)==1:
                Path(argv[argv.index("-o")+1]).write_bytes(valid_bytes)
                return subprocess.CompletedProcess(argv,22,stdout="503\t",stderr="")
            return subprocess.CompletedProcess(argv,0,stdout="200\t",stderr="")
        p=d/"stale-bytes.jar"
        with patch.object(subprocess,"run",side_effect=stale_wire), redirect_stdout(StringIO()):
            try:acquire(good,p)
            except Rejection as error:assert error.kind=="SIZE"
            else:raise AssertionError("previous-attempt bytes promoted without a body")
        assert calls==[good.sources[0].url]*2 and not p.exists() and not list(d.glob(".pinned-*"))
    print("PASS pinned source controls: allowed HTTP and known transport only; terminal errors, stale bytes and foreign redirects fail closed")

def stage(home):
    need(home.is_absolute() and home==home.resolve(strict=True) and home.is_dir()
         and home.name.startswith("craftai-workshop-268."),"HOME")
    mods=home/"runtime-pins"
    need(mods.is_dir() and not mods.is_symlink() and not list(mods.iterdir()),"MOD_DIR")
    acquire(HMC_PIN,home/HMC_PIN.name)
    for p in pins():acquire(p,mods/p.name)

def main():
    parser=ArgumentParser()
    group=parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--self-test",action="store_true")
    group.add_argument("--home",type=Path)
    args=parser.parse_args()
    try:
        if args.self_test:check_self()
        else:stage(args.home)
    except Rejection as e:
        print("FAIL workshop_pinned_assets_"+e.kind)
        return 1
    except (OSError,UnicodeError):
        print("FAIL workshop_pinned_assets_LOCAL_IO")
        return 1
    return 0

if __name__=="__main__":
    raise SystemExit(main())
