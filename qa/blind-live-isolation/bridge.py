"""Host half of the private, bounded live game seam. No provider or credentials in this module."""
from dataclasses import dataclass
import os
import re
import select
import stat
import time

MAX_FRAME = 384
MAX_ACTIONS_PER_ARM = 8
TOKEN = re.compile("[0-9a-f]{32}")
ID = re.compile("[a-z0-9_.-]{1,24}:[a-z0-9_./-]{1,100}")
STATION = re.compile("s[1-9][0-9]?")
COUNT = re.compile("[1-9][0-9]{0,15}")
ARMS = ("cold", "warm", "changed")
ACTIONS = {"locate", "read", "recall"}
CONTROLS = {"begin", "reload", "await_revoke", "close"}


class Denied(Exception):
    pass


def need(condition, code="invalid_frame"):
    if not condition:
        raise Denied(code)


@dataclass(frozen=True)
class Observation:
    arm: str
    tick: int
    generation: int
    sample: int
    station: str
    recipe: str
    material: str
    units: int

    def for_model(self):
        # No trusted run ID, private provenance, arm label, raw reply, or template answer.
        return {"status": "current", "station": self.station, "recipe": self.recipe,
                "input": self.material, "output": "mekanism:dust_iron", "output_count": self.units}


class PipeIO:
    '''Two kernel FIFOs on a mount shared read-only with the isolated game; read/write only, no game-to-host calls.'''
    def __init__(self, directory):
        root = os.open(directory, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW | os.O_CLOEXEC)
        self.in_fd = self.out_fd = None
        try:
            need(stat.S_IMODE(os.fstat(root).st_mode) == 0o700)
            for field, name in (("in_fd", "from_game"), ("out_fd", "to_game")):
                os.mkfifo(name, mode=0o600, dir_fd=root)
                fd = os.open(name, os.O_RDWR | os.O_NONBLOCK | os.O_NOFOLLOW | os.O_CLOEXEC, dir_fd=root)
                setattr(self, field, fd)
                info = os.fstat(fd)
                need(stat.S_ISFIFO(info.st_mode) and stat.S_IMODE(info.st_mode) == 0o600)
        except Exception:
            self.close()
            raise
        finally:
            os.close(root)
        self.timeout = 8

    def settimeout(self, seconds):
        self.timeout = seconds

    def recv(self, limit):
        if not select.select([self.in_fd], [], [], self.timeout)[0]:
            raise TimeoutError()
        return os.read(self.in_fd, limit)

    def sendall(self, row):
        # Each bounded frame is smaller than the Linux guaranteed PIPE_BUF minimum (512).
        if not select.select([], [self.out_fd], [], self.timeout)[1]:
            raise TimeoutError()
        if os.write(self.out_fd, row) != len(row):
            raise OSError()

    def close(self):
        for field in ("out_fd", "in_fd"):
            fd = getattr(self, field)
            if fd is not None:
                os.close(fd)
                setattr(self, field, None)

    def __enter__(self):
        return self

    def __exit__(self, *unused):
        self.close()


class Frames:
    def __init__(self, conn):
        self.conn = conn
        self.pending = bytearray()

    def take(self, timeout=8):
        deadline = time.monotonic() + timeout
        while b"\n" not in self.pending:
            remaining = deadline - time.monotonic()
            need(remaining > 0 and len(self.pending) <= MAX_FRAME)
            self.conn.settimeout(remaining)
            try:
                chunk = self.conn.recv(MAX_FRAME + 1 - len(self.pending))
            except OSError:
                raise Denied("peer_timeout_or_closed") from None
            need(bool(chunk) and len(self.pending) + len(chunk) <= MAX_FRAME)
            self.pending.extend(chunk)
        row, _, rest = self.pending.partition(b"\n")
        self.pending = bytearray(rest)
        need(re.fullmatch(rb"[a-zA-Z0-9_./: -]{1,382}", row) is not None)
        parts = row.decode("ascii").split(" ")
        need(all(parts))
        return parts

    def give(self, parts):
        row = " ".join(parts).encode("ascii")
        need(re.fullmatch(rb"[a-zA-Z0-9_./: -]{1,382}", row) is not None)
        try:
            self.conn.settimeout(8)
            self.conn.sendall(row + b"\n")
        except OSError:
            raise Denied("peer_timeout_or_closed") from None


class Bridge:
    """Only the host can request controls. Permanently fail closed on protocol mismatch."""
    def __init__(self, conn, nonce, observed_aliases=()):
        need(TOKEN.fullmatch(nonce) and type(observed_aliases) is tuple and len(observed_aliases) <= 8
             and all(type(s) is str and STATION.fullmatch(s) for s in observed_aliases))
        self.wire = Frames(conn)
        self.nonce = nonce
        self.sequence = self.arm = self.actions = self.generation = self.tick = self.sample = 0
        self.phase = "new"
        self.stations = set(observed_aliases)
        self.first_station = self.recipe = self.old_input = None

    def handshake(self):
        try:
            need(self.phase == "new")
            need(self.wire.take() == ["C1", self.nonce, "ready"])
            self.phase = "ready"
        except Exception:
            self.phase = "failed"
            raise

    def _exchange(self, action, arg="-", extra_timeout=8):
        self.sequence += 1
        number = str(self.sequence)
        arm = ARMS[self.arm]
        self.wire.give(["C1", self.nonce, number, arm, action, arg])
        reply = self.wire.take(extra_timeout)
        need(len(reply) >= 5 and reply[:4] == ["C1", self.nonce, number, arm])
        return reply[4:]

    def begin_arm(self):
        try:
            need((self.arm == 0 and self.phase == "ready")
                 or (self.arm == 1 and self.phase == "next")
                 or (self.arm == 2 and self.phase == "reloaded"), "invalid_transition")
            need(self._exchange("begin") == ["ok"])
            self.phase = "active"
            self.actions = 0
        except Exception:
            self.phase = "failed"
            raise

    def _observation(self, reply, action, arg):
        need(len(reply) == 8 and reply[0] == "current")
        _, tick, generation, sample, station, recipe, material, units = reply
        need(COUNT.fullmatch(tick) and COUNT.fullmatch(sample) and COUNT.fullmatch(units)
             and generation == str(self.generation) and STATION.fullmatch(station)
             and ID.fullmatch(recipe) and ID.fullmatch(material) and 1 <= int(units) <= 64)
        tick, sample, units = int(tick), int(sample), int(units)
        need(tick >= self.tick and sample > self.sample, "stale_observation")
        if action == "read":
            need(station == arg, "wrong_station")
        if self.first_station is None:
            need(self.arm == 0, "missing_cold_baseline")
            self.first_station, self.recipe, self.old_input = station, recipe, material
        need(station == self.first_station and recipe == self.recipe, "wrong_station_or_recipe")
        need((material == self.old_input) == (self.arm < 2), "wrong_reloaded_input")
        self.tick, self.sample = tick, sample
        return Observation(ARMS[self.arm], tick, self.generation, sample, station, recipe, material, units)

    def tool(self, action, arguments):
        # Parsed by the trusted host. Forbidden actions, labels and fields never reach the game.
        try:
            need(self.phase == "active" and type(action) is str and action in ACTIONS
                 and type(arguments) is dict and self.actions < MAX_ACTIONS_PER_ARM, "tool_rejected")
            if action == "read":
                need(set(arguments) == {"station"} and type(arguments["station"]) is str
                     and STATION.fullmatch(arguments["station"]), "tool_rejected")
                arg = arguments["station"]
                # A connector may supply aliases from standard visible-world tools, never raw coordinates here.
                need(arg in self.stations, "unknown_station")
            else:
                need(not arguments, "tool_rejected")
                arg = "-"
            self.actions += 1
            reply = self._exchange(action, arg)
            if reply == ["unavailable"]:
                return {"status": "unavailable"}, None
            if action == "locate":
                need(len(reply) == 2 and reply[0] == "visible" and STATION.fullmatch(reply[1]))
                self.stations.add(reply[1])
                return {"status": "visible", "station": reply[1]}, None
            seen = self._observation(reply, action, arg)
            self.stations.add(seen.station)
            return seen.for_model(), seen
        except Exception:
            self.phase = "failed"
            raise

    def advance(self):
        # Each arm is a new model context, but the game-controlled locator persists within this one scope.
        try:
            need(self.phase == "active", "invalid_transition")
            if self.arm == 0:
                self.arm, self.phase = 1, "next"
            elif self.arm == 1:
                need(self._exchange("reload", extra_timeout=35) == ["reloaded", "1"])
                self.arm, self.generation, self.phase = 2, 1, "reloaded"
            else:
                self.phase = "finished"
        except Exception:
            self.phase = "failed"
            raise

    def revoke_then_close(self):
        try:
            need(self.phase == "finished", "invalid_transition")
            # Witness waits for actual owner F7 and calls real recall; success here is still not NBT/lock proof.
            need(self._exchange("await_revoke", extra_timeout=30) == ["revoked", "unavailable"])
            need(self._exchange("close", extra_timeout=45) == ["stopped"])
            self.phase = "closed_claimed"
        except Exception:
            self.phase = "failed"
            raise
