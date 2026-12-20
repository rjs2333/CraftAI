package craftai.alloyqa;

/** Keep disposable test identities encodable by the native 1.21.1 ADD_PLAYER profile codec. */
final class FixtureProfile {
    private FixtureProfile() {}

    static String awakeningName() {
        return checked("AwakeAlloyQA");
    }

    static String checked(String name) {
        if (name == null || !name.matches("[A-Za-z0-9_]{1,16}")) {
            throw new IllegalArgumentException("fixture_profile_name_invalid");
        }
        return name;
    }
}
