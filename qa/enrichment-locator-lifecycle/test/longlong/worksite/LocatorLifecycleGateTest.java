package longlong.worksite;

public final class LocatorLifecycleGateTest {
    public static void main(String[] args) {
        String fields="locator-lua-1234567890abcdef 00000000-0000-0000-0000-000000000001 00000000-0000-0000-0000-000000000002 ";
        var valid=LocatorNativeLifecycle.parse(fields+"7 8\n");
        if (valid==null || valid.generation()!=7 || valid.seconds()!=8 || valid.owner().equals(valid.body())) throw new AssertionError();
        for (String bad:java.util.List.of("0 8\n","7 0\n","7 31\n","7 8","07 1\n","7 8\n junk"))
            if (LocatorNativeLifecycle.parse(fields+bad)!=null) throw new AssertionError();
        if (LocatorNativeLifecycle.parse(fields.replace("000000000002","000000000001")+"7 8\n")!=null
                || LocatorNativeLifecycle.parse(fields.replace("locator-lua","not-the-fixture")+"7 8\n")!=null)
            throw new AssertionError();
        if (LocatorNativeLifecycle.freshGeneration(7,7) || LocatorNativeLifecycle.freshGeneration(7,6)
                || !LocatorNativeLifecycle.freshGeneration(7,8)) throw new AssertionError();
        if (LocatorNativeLifecycle.elapsed(10,1_000_000_009L,1) || !LocatorNativeLifecycle.elapsed(10,1_000_000_010L,1)
                || !LocatorNativeLifecycle.elapsed(10,9,1)) throw new AssertionError();
        System.out.println("PASS exact trusted host permit shape, consumed-generation fence and monotonic expiration");
    }
}
