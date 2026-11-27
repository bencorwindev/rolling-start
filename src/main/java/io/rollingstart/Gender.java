package io.rollingstart;

// A driver's gender, used for names and for how the game refers to them
public enum Gender {
    MALE("Male", "he", "his"),
    FEMALE("Female", "she", "her");

    private final String displayName;
    private final String pronoun;
    private final String possessive;

    Gender(String displayName, String pronoun, String possessive){
        this.displayName = displayName;
        this.pronoun = pronoun;
        this.possessive = possessive;
    }

    public String getDisplayName(){
        return displayName;
    }
    public String getPronoun(){
        return pronoun;
    }
    public String getPossessive(){
        return possessive;
    }
}
