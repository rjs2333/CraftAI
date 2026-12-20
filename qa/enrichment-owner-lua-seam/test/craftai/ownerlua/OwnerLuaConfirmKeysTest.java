package craftai.ownerlua;

public final class OwnerLuaConfirmKeysTest {
    private static void need(boolean ok){ if (!ok) throw new AssertionError("unsafe native confirmation key"); }
    public static void main(String[] args) {
        int[] activation={32,257,335};
        for (int phase=0;phase<=8;phase++) for (int k:activation)
            need(OwnerLuaFixture.ConfirmKeys.intercepted(phase,k)==(phase>=4 && phase<=6));
        for (int phase=4;phase<=6;phase++) {
            need(!OwnerLuaFixture.ConfirmKeys.intercepted(phase,256)); // Escape
            need(!OwnerLuaFixture.ConfirmKeys.intercepted(phase,258)); // Tab focus
            need(!OwnerLuaFixture.ConfirmKeys.intercepted(phase,296)); // F7 withdrawal
            for (int k:activation) {
                for (int mask=0;mask<16;mask++) {
                    boolean window=(mask&1)!=0,screen=(mask&2)!=0,yes=(mask&4)!=0,used=(mask&8)!=0;
                    need(OwnerLuaFixture.ConfirmKeys.allowed(phase,k,window,screen,yes,used)
                         ==(phase==6 && k==257 && mask==7));
                }
            }
        }
        System.out.println("PASS sole first same-window Yes Enter; early Enter, Space, keypad Enter and lost focus denied");
    }
}
