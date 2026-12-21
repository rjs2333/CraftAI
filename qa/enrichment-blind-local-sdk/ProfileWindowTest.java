package craftai.blindlocal;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

final class ProfileWindowTest {
    private static void need(boolean yes){ if (!yes) throw new AssertionError("profile_witness_short_window"); }
    public static void main(String[] args) throws Exception {
        long t=123L;
        need(!BlindLocalSdkWitness.beforeWindow(0,1));
        need(!BlindLocalSdkWitness.beforeWindow(t,t-1));
        need(BlindLocalSdkWitness.beforeWindow(t,t));
        need(BlindLocalSdkWitness.beforeWindow(t,t+19_999_999_999L));
        need(!BlindLocalSdkWitness.beforeWindow(t,t+20_000_000_000L));
        need(!BlindLocalSdkWitness.beforeWindow(t,t+30_000_000_000L));
        need(BlindLocalSdkWitness.beforeWindow(-500,-499));
        String goal="请告诉我这里现在能用富集室把什么材料做成铁粉。先别放东西，也别改机器。";
        need(BlindLocalSdkWitness.localTip(goal,"cold"));
        need(!BlindLocalSdkWitness.localTip(goal,"warm") && !BlindLocalSdkWitness.localTip(goal,"changed"));
        try { BlindLocalSdkWitness.localTip(goal+"直接猜", "cold"); throw new AssertionError("invalid_goal"); }
        catch (IllegalArgumentException expected) {}
        filesystem();
        System.out.println("PASS canonical world/datapacks gate before first write, 1 permitted pack and all negatives unchanged");
        System.out.println("PASS monotonic test boundary excludes a natural 30-second expiry from the F7 case");
    }
    interface Attempt { Path run() throws Exception; }
    private static void refused(Attempt attempt) throws Exception {
        try { attempt.run(); throw new AssertionError("wrote_unapproved_datapack"); }
        catch (IllegalStateException|java.io.IOException expected) {}
    }
    private static void empty(Path p) throws Exception { try(var rows=Files.list(p)){need(rows.findAny().isEmpty());} }
    private static void filesystem() throws Exception {
        Path base=Files.createTempDirectory("blind-profile-filesystem-test-").toRealPath();
        try {
            String nonce="a".repeat(16);
            Path game=Files.createDirectory(base.resolve("private_game"));
            Path saves=Files.createDirectory(game.resolve("saves"));
            Path world=Files.createDirectory(saves.resolve("locator-blind-local-"+nonce));
            Path dat=Files.createDirectory(world.resolve("datapacks"));
            Path old=Files.createDirectory(base.resolve("old_formal_world"));
            Path oldData=Files.createDirectory(old.resolve("datapacks"));
            refused(()->BlindLocalSdkWitness.createFixturePack(false,game,world,dat,world,nonce));
            refused(()->BlindLocalSdkWitness.createFixturePack(true,game,old,oldData,old,nonce));
            refused(()->BlindLocalSdkWitness.createFixturePack(true,game,world,dat,world,"b".repeat(16)));
            refused(()->BlindLocalSdkWitness.createFixturePack(true,game,world,oldData,world,nonce));
            empty(dat);empty(oldData);
            Files.delete(dat);Files.createSymbolicLink(dat,oldData);
            refused(()->BlindLocalSdkWitness.createFixturePack(true,game,world,dat,world,nonce));
            empty(oldData);
            Files.delete(dat);Files.delete(world);Files.createSymbolicLink(world,old);
            refused(()->BlindLocalSdkWitness.createFixturePack(true,game,world,dat,world,nonce));
            empty(oldData);
            Files.delete(world);Files.delete(saves);Files.createSymbolicLink(saves,base.resolve("no_saves"));
            refused(()->BlindLocalSdkWitness.createFixturePack(true,game,world,dat,world,nonce));
            need(!Files.exists(base.resolve("no_saves")));
            Files.delete(saves);Files.createDirectory(saves);Files.createDirectory(world);Files.createDirectory(dat);
            Path pack=dat.resolve("craftai-blind-fixture-override");
            Files.createSymbolicLink(pack,oldData);
            refused(()->BlindLocalSdkWitness.createFixturePack(true,game,world,dat,world,nonce));
            empty(oldData);
            Files.delete(pack);
            // Real .267 LevelResource.ROOT appends "." instead of returning the bare directory.
            refused(()->BlindLocalSdkWitness.createFixturePack(true,game,world.resolve("../").resolve(world.getFileName()),
                                                              dat,world,nonce));
            need(BlindLocalSdkWitness.createFixturePack(true,game,world.resolve("."),dat,world,nonce).equals(pack));
            refused(()->BlindLocalSdkWitness.createFixturePack(true,game,world,dat,world,nonce));
            try(var files=Files.list(dat)){need(files.toList().equals(java.util.List.of(pack)));}
            empty(pack);empty(oldData);
        } finally {
            try(var files=Files.walk(base)){for(var file:files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);}
        }
    }
}
