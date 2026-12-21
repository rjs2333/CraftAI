"""Defensive controls for hostile-shaped synthetic receipts and trusted host kernel policy."""
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch
import os
import unittest

import host_attest as h
from safe_tree import load,directory,root_fd
import test_single as sample
from test_single import RUN


def fake_policy():
    uid=1001
    info={k:"0000000000000000" for k in h.ZERO}
    info|={"Uid":"1001 1001 1001 1001","Gid":"1001 1001 1001 1001","NoNewPrivs":"1","NSpid":"1297 1"}
    status="\n".join(f"{k}:\t{v}" for k,v in info.items()).encode()
    points={k:("ro,nosuid,nodev","ext4") for k in
            ("/","/usr","/observer","/jdk21","/jdk25","/bridge","/proc","/dev/null","/dev/zero","/dev/urandom","/etc/fonts")}
    points.update({"/proc":("ro,nosuid,nodev,noexec","proc"),"/tmp":("rw,nosuid,nodev,noexec","tmpfs"),
                   "/dev/shm":("rw,nosuid,nodev,noexec","tmpfs"),"/work":("rw,nosuid,nodev","ext4")})
    mounts="\n".join(f"{i} 1 0:1 / {k} {a} - {kind} none rw" for i,(k,(a,kind)) in enumerate(points.items(),2)).encode()
    return dict(status=status,mounts=mounts,nss=["inside"]*5,outer=["host"]*5,dev=b"head\nhead2\nlo: 1\n",
                ipv6=b"00000000000000000000000000000001 01 80 10 80 lo\n",
                ipv4_routes=b"Iface\tDestination\n",uid=uid,gid=uid)


class Boundary(unittest.TestCase):
    def test_kernel_attestation_negatives(self):
        g=fake_policy(); h.verify_policy(**g)
        for k,v in (
            ("status",g["status"].replace(b"NoNewPrivs:\t1",b"NoNewPrivs:\t0")),
            ("status",g["status"].replace(b"CapBnd:\t0",b"CapBnd:\t9")),
            ("status",g["status"].replace(b"NSpid:\t1297 1",b"NSpid:\t1297 11")),
            ("nss",["inside","inside","host","inside","inside"]),
            ("mounts",g["mounts"].replace(b"/bridge ro",b"/bridge rw")),
            ("mounts",g["mounts"]+b"\n999 1 0:1 / /host rw - ext4 none rw"),
            ("dev",g["dev"]+b"eth0: 1\n"),
            ("ipv6",g["ipv6"].replace(b"00000000000000000000000000000001",b"fe800000000000000000000000000001")),
            ("ipv4_routes",g["ipv4_routes"]+b"eth0 00000000"),
        ):
            with self.subTest(case=k), self.assertRaises(ValueError): h.verify_policy(**(g|{k:v}))

    def test_trusted_outer_candidate_binds_nonce_mount_inode_and_fd(self):
        with TemporaryDirectory() as p:
            d=Path(p)
            enclosure=d/"root";enclosure.mkdir()
            paths={"":enclosure}
            for key in ("bridge","work","observer","jdk21","jdk25","usr"):
                source=d/("mount-"+key);source.mkdir();paths[key]=source
                (enclosure/key).symlink_to(source,target_is_directory=True)
            proc=d/"synthetic-proc";proc.mkdir()
            for name in ("fd","net","ns"): (proc/name).mkdir()
            (proc/"root").symlink_to(enclosure,target_is_directory=True)
            (proc/"cwd").symlink_to(enclosure,target_is_directory=True)
            g=fake_policy()
            for key,body in (("status",g["status"]),("mountinfo",g["mounts"]),("net/dev",g["dev"]),
                         ("net/if_inet6",g["ipv6"]),("net/route",g["ipv4_routes"])):
                (proc/key).write_bytes(body)
            for key in h.NS: (proc/"ns"/key).symlink_to("inside")
            (proc/"environ").write_bytes(b"HOME=/work\x00LANG=C.UTF-8\x00PATH=/jdk21/bin:/usr/bin:/usr/sbin\x00")
            cmd=b"\x00".join([b"/usr/bin/python3",b"-IB",h.SCRIPT,RUN.encode(),b"test",b"1",b"2",b"198",b"ns",b"mode",b""])
            (proc/"cmdline").write_bytes(cmd)
            (proc/"stat").write_bytes(b"126 (synthetic process) R 77 "+b"0 "*17+b"123 0")
            # Only this kernel-shaped synthetic view is used; test never calls sudo or actual process access.
            self.assertTrue(h.target(proc,paths,g["outer"],1001,1001,RUN,"198"))
            self.assertFalse(h.target(proc,paths,g["outer"],1001,1001,"f"*16,"198"))
            with self.assertRaises(ValueError): h.target(proc,paths|{"bridge":d},g["outer"],1001,1001,RUN,"198")
            (proc/"fd/198").symlink_to(d/"test")
            with self.assertRaises(ValueError): h.target(proc,paths,g["outer"],1001,1001,RUN,"198")

    def test_fifo_symlink_hardlink_large_and_permissions_do_not_read(self):
        with TemporaryDirectory() as path:
            root=Path(path)
            (root/"leaf").mkdir(mode=0o700)
            clean=root/"leaf"/"ok"; clean.write_text("ok"); clean.chmod(0o600)
            os.mkfifo(root/"leaf"/"fifo",0o600)
            (root/"leaf"/"link").symlink_to(clean)
            (root/"bad_directory").symlink_to(root/"leaf",target_is_directory=True)
            too=root/"leaf"/"too"; too.write_bytes(b"x"*9)
            loose=root/"leaf"/"loose"; loose.write_text("x"); loose.chmod(0o666)
            with root_fd(root) as base, directory(base,"leaf") as leaf:
                self.assertEqual(load(leaf,"ok",8,0o600),b"ok")
                for bad in ("fifo","link","too","loose",".","../leaf/ok"):
                    with self.subTest(bad=bad),self.assertRaises((ValueError,OSError)): load(leaf,bad,8)
                os.link(clean,root/"leaf"/"hard")
                with self.assertRaises(ValueError): load(leaf,"hard",8)
                with self.assertRaises(OSError):
                    with directory(base,"bad_directory"): pass

    def test_fake_shared_marker_irrelevant_and_closed_dir_stays_pinned(self):
        fixture=sample.Review(); fixture.setup_save(); self.addCleanup(fixture.doCleanups)
        from closeout import closeout_fd
        with TemporaryDirectory() as p:
            root=Path(p)
            (root/"isolation-verified").write_text("isolated_keyless_v1\n")
            original=root/"game";fixture.game.rename(original)
            with root_fd(root) as home, directory(home,"game") as exact:
                original.rename(root/"original")
                original.mkdir(mode=0o700)
                (original/"isolation-verified").write_text("isolated_keyless_v1\n")
                self.assertEqual(closeout_fd(exact,RUN)["real_lua_calls"],3)
                trace=root/"original/owner-lua-control/private.jsonl"
                trace.rename(trace.with_suffix(".original"))
                os.mkfifo(trace,0o600)
                with self.assertRaises(ValueError): closeout_fd(exact,RUN)

if __name__=="__main__": unittest.main()
