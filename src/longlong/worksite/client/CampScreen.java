package longlong.worksite.client;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import longlong.worksite.CampPage;
import longlong.worksite.JournalBusiness;
import longlong.worksite.LanternWalk;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Game-local desk. A live next step takes the player into a picker, a review, or a reading. */
public final class CampScreen extends Screen {
    private enum Page {
        NIGHT(Items.TORCH), SHOP(Items.EMERALD), ORDERS(Items.CHEST), RECEIPTS(Items.BOOK),
        VILLAGE(Items.BELL), PANTRY(Items.CRAFTING_TABLE), WORKSHOP(Items.FURNACE), BUILD(Items.LANTERN),
        FRIENDS(Items.NOTE_BLOCK), ALBUM(Items.MAP);
        final Item icon;
        final String key;
        Page(Item item) {
            icon = item;
            key = name().toLowerCase(Locale.ROOT);
        }
    }

    private record Step(String key, String route) {}

    private static final int INK = 0xFF372C21;
    private static final int GREEN = 0xFF125C56;
    private static final int GOLD = 0xFFFFDB8A;
    private static final int PAPER = 0xFFFFF1D3;
    private static WeakReference<net.minecraft.client.multiplayer.ClientPacketListener> lastVisit = new WeakReference<>(null);
    private static Page bookmark;
    private CampPage facts;
    private Page page;
    private int x, y, split, end, foot, age;
    private final Key[] keys = new Key[6];
    private List<Step> steps;
    private CompletableFuture<CampPage> refresh;

    private CampScreen(CampPage facts) {
        super(text("title"));
        this.facts = facts;
        var connection = Minecraft.getInstance().getConnection();
        page = connection != null && lastVisit.get() == connection && bookmark != null ? bookmark
                : !facts.configured() || facts.walk().inProgress() ? Page.NIGHT : Page.SHOP;
    }

    public static void open(CampPage page) {
        var mc = Minecraft.getInstance();
        JournalController.display(mc, () -> {
            if (mc.getSingleplayerServer() == page.server() && !page.server().isPublished()
                    && mc.player != null && mc.player.getUUID().equals(page.owner())
                    && (JournalController.presenting() || mc.screen == null || mc.screen instanceof ChatScreen))
                mc.setScreen(new CampScreen(page));
        });
    }

    private static Component text(String key, Object... args) {
        return Component.translatableEscape("ourscraft.desk." + key, args);
    }

    @Override protected void init() {
        int w = Math.min(452, width-12), h = Math.min(270, height-12);
        x = (width-w)/2;
        y = (height-h)/2;
        split = x + Math.max(100, w*27/100);
        end = x+w;
        foot = y+h;
        int spacing = (h-32)/Page.values().length;
        for (Page tab : Page.values()) {
            int top = y + 26 + spacing*tab.ordinal();
            addRenderableWidget(new Key(x+4, top, split-x-8, spacing-2, text(tab.key), tab, () -> browse(tab)));
        }
        addRenderableWidget(new JournalTab(split-43,y+5,true,
                () -> JournalController.visit(this,"@settings")));
        addRenderableWidget(new JournalTab(split-22,y+5,false,
                () -> JournalController.visit(this,"@help/"+(page==Page.NIGHT ? "start" : page.key))));
        addRenderableWidget(new Key(end-197,y+5,54,17,Component.translatable("ourscraft.star.short"),null,
                () -> JournalController.visit(this,"@stars")));
        addRenderableWidget(new Key(end-140,y+5,39,17,JournalFrame.ui("more"),null,
                () -> JournalController.visit(this,"@more/"+page.key)));
        addRenderableWidget(new Key(end-98,y+5,72,17,text("guide"),null,
                () -> JournalController.visit(this,"@play")));
        addRenderableWidget(new Key(end-22,y+5,17,17,Component.literal("×"),null,this::onClose));
        for (int i=0; i<keys.length; i++) {
            int n=i;
            keys[i]=addRenderableWidget(new Key(0,0,1,20,Component.empty(),null,()->choose(n)));
        }
        browse(page);
        age = 19;
        setInitialFocus(keys[0]);
    }

    private List<Step> actions() {
        return switch (page) {
            case NIGHT -> nightActions();
            case SHOP -> {
                var first = !facts.configured()
                        ? new Step("stock", "base goods " + facts.price() + " 3")
                        : !facts.till() ? new Step("till","base till")
                        : facts.working() ? new Step("stop","base stop") : new Step("open","base open " + facts.limit());
                var last = facts.configured() ? new Step("revoke","base revoke") : new Step("ask","shop status");
                yield List.of(first, new Step("status","base status"), new Step("bench","base bench"),
                        new Step("road","base road"), new Step("inspect","base inspect"),last);
            }
            case ORDERS -> List.of(new Step("order","base order 8"), new Step("cancel","base cancel"),
                    new Step("sales","base focus sales"), new Step("lights","base focus road"),
                    new Step("balance","base focus balance"), new Step("limits","base open " + facts.limit()));
            case RECEIPTS -> List.of(new Step("history","base ledger"), new Step("opening","shop first"));
            case VILLAGE -> List.of(new Step("commission","commission status"), new Step("story","story"),
                    facts.annex().isEmpty() ? new Step("annex","base annex") : new Step("noannex","base noannex"),
                    new Step("inspect","base inspect"), new Step("suggest","base ideas"),
                    facts.ideas()>0 ? new Step("noideas","base ideas off") : new Step("gift","souvenir"));
            case PANTRY -> List.of(new Step("hand","pantry hand"), new Step("ideas","pantry"),
                    new Step("diagram","@pick/recipe"), new Step("spare","pantry chest"),
                    new Step("plan","@pick/plan"), new Step("bill","@pick/chest"));
            case WORKSHOP -> List.of(new Step("look","checkup"),new Step("detail","checkup detail"),
                    new Step("coach","coach"),new Step("quote","@pick/quote"),
                    new Step("teach","skill teach fuel service"),new Step("skills","skill list"));
            case BUILD -> List.of(new Step("porch","relay blueprint porch"),new Step("views","relay blueprint view"),
                    new Step("blueprint","relay blueprint"),new Step("together","relay start fusion"),
                    new Step("demo","skill demo 1 coal"),new Step("exam","skill exam 1 coal"));
            case FRIENDS -> List.of(new Step("crew","crew"),new Step("tales","crew tales"),
                    new Step("watch","lookout"),new Step("quiet","lookout quiet"),
                    facts.remote()?new Step("remoteoff","base remote off"):new Step("remoteon","base remote on"),
                    new Step("pair","connect"));
            case ALBUM -> List.of(new Step("story","story"),new Step("album","album"),
                    new Step("gift","souvenir"),new Step("travel","journey plan high"),
                    new Step("journal","journey journal"),new Step("wish","wish offer"));
        };
    }

    private List<Step> nightActions() {
        var walk = facts.walk();
        var first = switch (walk.step()) {
            case GOODS -> new Step("stock", "base goods " + facts.price() + " 3");
            case TILL -> new Step("till", "base till");
            case ROAD -> new Step("road", "base road");
            case INVITE -> new Step("promise", "story start");
            case OFFER, DELIVER -> new Step("commission", "commission status");
            case READY -> new Step("depart", "base depart 1");
            case WALK, WAIT, RETURN, BACK, BLOCKED, MAKING -> new Step("status", "base status");
            case STOCK -> new Step("order_four", "base order 4");
            case KILN -> new Step("sprint", "factory sprint");
            case FIRING -> new Step("factory_status", "factory status");
            case MAIL -> new Step("mail", "story check");
            case CHECK -> new Step("inspect", "base inspect");
            case SIGN -> new Step("sign", "story check");
            case PRINT -> new Step("gift", "souvenir lamps");
            case BUYER, ALTERNATE, OTHER, REPAIR, CHOOSE, OTHER_ROUND -> new Step("story", "story");
            case RESUME -> new Step("open", "base open " + facts.limit());
        };
        var actions = new java.util.ArrayList<Step>();
        actions.add(first);
        if (walk.step() == LanternWalk.Step.READY) actions.add(new Step("depart_trade", "base depart 1 trade"));
        if (walk.step() == LanternWalk.Step.ALTERNATE) actions.add(new Step("switch_stock", "story stock"));
        if (walk.canSwitchToKiln()) actions.add(new Step("switch_kiln", "story kiln"));
        if (first.key.equals("gift") || first.key.equals("sign") || facts.inspected())
            actions.add(new Step("album","album"));
        if (facts.path() && !first.key.equals("commission")) {
            actions.add(walk.invited() || facts.lit() > 0 || facts.inspected()
                    ? new Step("commission","commission status") : new Step("offer","commission offer"));
        }
        if (facts.configured() && !facts.bench() && !facts.working() && !facts.inspected())
            actions.add(new Step("bench","base bench"));
        if (!facts.inspected() && !facts.working() && walk.step() != LanternWalk.Step.READY)
            actions.add(new Step("diagram","pantry recipe minecraft:torch"));
        if (facts.till() && !first.key.equals("story") && !first.key.equals("promise")) actions.add(new Step("story","story"));
        if (facts.working()) actions.add(new Step("stop","base stop"));
        else if (!first.key.equals("status")) actions.add(new Step("status","base status"));
        return actions;
    }

    private void browse(Page tab) {
        page = tab;
        bookmark = tab;
        lastVisit = new WeakReference<>(minecraft.getConnection());
        var offered = actions();
        steps = offered.subList(0,Math.min(keys.length,offered.size()));
        int width = end-split-20;
        for(int i=0; i<keys.length; i++) {
            var key=keys[i];
            key.visible=i<steps.size();
            if (!key.visible) continue;
            int col = i%2;
            int line = (steps.size()-1)/2 - i/2;
            int at = col*(width+4)/2;
            key.setX(split+10+at);
            key.setWidth((col+1)*(width+4)/2-at-4);
            key.setY(foot-39-23*line);
            key.primary=i==0;
            key.setMessage(text("do."+steps.get(i).key()));
            key.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                    longlong.worksite.JournalLabels.name(steps.get(i).route())));
        }
    }

    private boolean valid() {
        return minecraft.getSingleplayerServer()==facts.server() && !facts.server().isPublished()
                && minecraft.player!=null && facts.owner().equals(minecraft.player.getUUID());
    }

    private void choose(int index) {
        if (!valid()) {onClose(); return;}
        JournalController.visit(this, steps.get(index).route());
    }

    @Override public void tick() {
        if (!valid()) {onClose(); return;}
        if (refresh!=null && refresh.isDone()) {
            CampPage next=refresh.join();
            refresh=null;
            if(next==null){onClose();return;}
            if(!next.equals(facts)) {
                facts=next;
                browse(page);
            }
        }
        if (++age%20==0 && refresh==null) {
            var snapshot=facts;
            refresh=snapshot.server().submit(()->CampPage.current(snapshot.server(), snapshot.owner()));
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float time) {}

    private Component heading() {
        return switch(page) {
            case NIGHT -> facts.walk().step()==LanternWalk.Step.MAKING
                    ? text("night.making.title", facts.made(), facts.requested())
                    : text("night."+facts.walk().step().name().toLowerCase(Locale.ROOT)+".title");
            case SHOP -> {
                if (!facts.configured()) yield text("setup");
                if (!facts.till()) yield text("setup_till");
                yield text("shop_info", facts.product().getDescription(), facts.keep(), facts.limit());
            }
            case ORDERS -> facts.requested()>0 ? text(facts.cancelled()?"cancelled":"ordered",facts.made(),facts.requested())
                    : text("orders_title");
            case RECEIPTS -> text("receipts_title",facts.sales(),facts.earned());
            default -> text(page.key+"_title");
        };
    }

    private Component hint() {
        if (page==Page.NIGHT || page==Page.SHOP && facts.lit()==3 && !facts.inspected() && facts.walk().inProgress()) {
            if (facts.walk().step()==LanternWalk.Step.WAIT)
                return Component.translatable("craftai.command.base.reason."+facts.reason());
            return text("night."+facts.walk().step().name().toLowerCase(Locale.ROOT)+".hint");
        }
        if (page==Page.VILLAGE && !facts.annex().isEmpty()) {
            if (facts.needed()==0)
                return JournalBusiness.text("build." + facts.buildingPreference());
            var shape=Component.translatable("craftai.command.base.annex."+facts.annex());
            return text("annex_progress",shape,facts.built(),facts.needed());
        }
        if (page==Page.ORDERS && facts.configured())
            return text("priority",Component.translatable("craftai.command.base.focus."+facts.priority()),
                    facts.shiftSales(),facts.limit());
        if (page!=Page.SHOP) return text(page.key+"_hint");
        if (!facts.configured()) return text("setup_hint");
        if (!facts.till()) return text("till_hint");
        if (!facts.working()) return text("rest_hint", facts.price());
        if (facts.lit()==3 && !facts.inspected()) return text("home_hint");
        return Component.translatable("craftai.command.base.reason."+facts.reason());
    }

    @Override public void render(GuiGraphics g,int mx,int my,float time) {
        g.fill(0,0,width,height,0x69081220);
        g.fill(x-2,y-2,end+2,foot+2,0xFF0A1824);
        g.fill(x,y,split,foot,0xFF172E40);
        g.fill(split,y,end,foot,PAPER);
        g.drawString(font, "ourscraft", x+7, y+10, GOLD,false);
        village(g);
        int l=split+10,w=end-l-10;
        if (end-l-201 >= 43) clipped(g,title,l,y+10,end-l-201,GOLD,mx,my);
        clipped(g,heading(),l,y+54,w,GREEN,mx,my);
        if(page==Page.RECEIPTS) {
            int step=Math.min(25,(foot-y-114)/5);
            int line=y+70;
            if(facts.receipts().isEmpty())clipped(g,text("empty"),l,line+3,w,INK,mx,my);
            for(var r:facts.receipts()){
                g.fill(l,line,l+w,line+step-2,0xFFF6E1B7);
                g.renderItem(r.item().getDefaultInstance(),l+3,line+(step-17)/2);
                var entry=text("receipt."+r.event(),r.day(),r.item().getDescription(),r.quantity(),r.earned());
                clipped(g,entry,l+22,line+(step-10)/2,w-25,INK,mx,my);
                line+=step;
            }
        } else {
            int line=y+71;
            for(var part:font.split(hint(),w)) {
                if(line+10>foot-111) break;
                g.drawString(font,part,l,line,INK,false);
                line+=11;
            }
            int band=foot-108;
            g.fill(l,band,l+w,band+17,0xFFF3DFB4);
            g.fill(l,band,l+2,band+17,0xFFC47C3D);
            if (page==Page.NIGHT) {
                if (band-line>=42) supplies(g,l,band-44,w);
                var walk=facts.walk();
                var note=text(walk.accepted()?"night.accepted":walk.invited()?"night.offered":"night.own",facts.lit());
                clipped(g,note,l+6,band+4,w-10,0xFF623D22,mx,my);
            } else if (page==Page.SHOP || page==Page.ORDERS) {
                if (band-line>=42) supplies(g,l,band-44,w);
                var info=text("stats",facts.sales(),facts.earned(),facts.crafted(),facts.lit());
                if (font.width(info)>w-10) info=text("stats_short",facts.sales(),facts.earned(),facts.lit());
                clipped(g,info,l+6,band+4,w-10,0xFF623D22,mx,my);
            } else {
                if (band-line>=30) {
                    var example=text(page.key+"_example");
                    g.renderItem(Items.WRITABLE_BOOK.getDefaultInstance(), l,band-24);
                    clipped(g,example,l+22,band-21,w-24,GREEN,mx,my);
                }
                var info=page==Page.VILLAGE ? text("village_note",facts.ideas()) : text(page.key+"_note");
                clipped(g,info,l+6,band+4,w-10,0xFF623D22,mx,my);
            }
        }
        Step selected = null;
        for (int i=0;i<steps.size();i++) {
            if(keys[i].isMouseOver(mx,my)) {selected=steps.get(i);break;}
            if(keys[i].isFocused())selected=steps.get(i);
        }
        clipped(g,selected == null ? text("choose_hint") : JournalFrame.hint(selected.route()),l,foot-14,w,0xFF6B533B,mx,my);
        super.render(g,mx,my,time);
    }

    private void supplies(GuiGraphics g,int left,int top,int width) {
        Item[] items={!facts.configured() || facts.product()==Items.AIR ? Items.CHEST : facts.product(),
                Items.EMERALD,Items.CRAFTING_TABLE,Items.TORCH};
        boolean[] ready={facts.configured(),facts.till(),facts.bench(),facts.path()};
        Component[] labels={facts.stock()<0?text("rail.stock"):text("rail.available",facts.stock()),text("rail.till"),
                text("rail.bench"),facts.path()?text("rail.lit",facts.lit()):text("rail.path")};
        for(int i=0;i<items.length;i++) {
            int x=left+(2*i+1)*width/8;
            if(i>0)g.fill(x-width/8,top+2,x-width/8+1,top+32,0xFFE0CAA2);
            g.renderItem(items[i].getDefaultInstance(),x-8,top);
            int color=ready[i]?GREEN:0xFF775944;
            int bar=ready[i]?0xFF228275:0xFFD5B88A;
            g.fill(x-12,top+18,x+12,top+20,bar);
            g.drawString(font,labels[i],x-font.width(labels[i])/2,top+24,color,false);
        }
    }

    private void clipped(GuiGraphics g,Component s,int x,int y,int limit,int color,int mx,int my) {
        if(font.width(s)<=limit) {g.drawString(font,s,x,y,color,false); return;}
        g.drawString(font,font.plainSubstrByWidth(s.getString(),limit-font.width("…"))+"…",x,y,color,false);
        if(mx>=x&&mx<x+limit&&my>=y-1&&my<y+11)g.renderTooltip(font,s,mx,my);
    }

    /** The three lights are the workstation's recorded placements. */
    private void village(GuiGraphics g) {
        g.fillGradient(split,y,end,y+47,0xFF11283C,0xFF547383);
        for (int at=split+5;at<end;at+=11) {
            int high=2+Math.floorMod(at*23,29);
            if(high>21||at>split+100)g.fill(at,y+high,at+1,y+high+1,0xFFB7D5D8);
        }
        g.fill(split,y+38,end,y+47,0xFF193C43);
        int c=end-47;
        for(int i=0;i<4;i++)g.fill(c-9-i*3,y+23+i*2,c+9+i*3,y+25+i*2,0xFF552F32);
        g.fill(c-15,y+31,c+15,y+43,0xFFAA6A40);
        g.fill(c-2,y+34,c+3,y+43,0xFF392933);
        for(int dir:new int[]{-1,1}) {
            int px=c+dir*9;
            g.fill(px-2,y+33,px+2,y+38,facts.working()?0xFFFFD178:0xFF5E4E4B);
        }
        for(int i=0;i<3;i++){
            int px=c-32-i*24;
            g.fill(px-1,y+34,px+1,y+44,0xFF2C2227);
            boolean lit=i<facts.lit();
            if(lit)g.fill(px-4,y+28,px+4,y+37,0x44FFCC5D);
            g.fill(px-2,y+30,px+2,y+35,lit?0xFFFFC659:0xFF242F39);
            if(lit)g.fill(px-1,y+31,px+1,y+34,0xFFFFFFCA);
        }
        int left=split+20;
        for(int i=0;i<5;i++)g.fill(left-i*2,y+23+i*3,left+2+i*2,y+26+i*3,0xFF142F3C);
        g.fill(left,y+38,left+2,y+42,0xFF322A30);
    }

    private final class Key extends AbstractButton {
        private final Page tab;
        private final Runnable run;
        private boolean primary;
        Key(int x,int y,int w,int h,Component label,Page tab,Runnable run) {
            super(x,y,w,h,label);
            this.tab=tab;
            this.run=run;
        }
        @Override public void onPress() {run.run();}
        @Override protected void updateWidgetNarration(NarrationElementOutput out) {defaultButtonNarrationText(out);}
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float time) {
            int l=getX(),t=getY(),r=l+getWidth(),b=t+getHeight();
            boolean hot=isHoveredOrFocused();
            if(tab!=null) {
                if (page==tab||hot) {
                    g.fill(l,t,r,b,page==tab?0xFF315364:0xFF254657);
                    g.fill(l,t,l+2,b,page==tab?GOLD:0xFF6FACAC);
                }
                g.renderItem(tab.icon.getDefaultInstance(),l+5,t+(getHeight()-16)/2);
                g.drawString(font,getMessage(),l+25,t+(getHeight()-9)/2,page==tab?GOLD:0xFFE4F1F2,false);
            } else {
                g.fill(l,t,r,b,primary?0xFF113D3D:0xFFAF8049);
                g.fill(l,t,r,b-2,primary?(hot?0xFF277966:GREEN):(hot?0xFFFFD27C:0xFFF1CB8B));
                JournalFrame.center(g,font,getMessage(),l,t,getWidth(),getHeight(),primary?0xFFFFFFFF:INK);
            }
        }
    }
}
