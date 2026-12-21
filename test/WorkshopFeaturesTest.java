import longlong.worksite.WorkshopFeatures;
import longlong.worksite.WorkshopFeatures.Choice;
import longlong.worksite.WorkshopFeatures.Feature;
import longlong.worksite.WorkshopFeatures.Profile;

public final class WorkshopFeaturesTest {
    public static void main(String[] args) {
        int checks = 0;
        for (var profile : Profile.values()) {
            for (var feature : Feature.values()) {
                boolean includeInBasic = feature == Feature.RECIPES || feature == Feature.INVENTORY;
                assert WorkshopFeatures.enabled(profile, feature, Choice.PRESET)
                        == (profile == Profile.COMPANION || includeInBasic) : feature;
                assert WorkshopFeatures.enabled(profile, feature, Choice.ON) : feature;
                assert !WorkshopFeatures.enabled(profile, feature, Choice.OFF) : feature;
                checks += 3;
            }
        }
        System.out.println("PASS " + checks + " starter preset and feature override cases");
    }
}
