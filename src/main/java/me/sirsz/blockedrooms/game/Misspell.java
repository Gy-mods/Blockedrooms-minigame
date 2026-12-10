package me.sirsz.blockedrooms.game;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** A mimic's name tag: the player's name with exactly one letter wrong, so it looks right at a glance. */
public final class Misspell {

    private static final String VOWELS = "aeiou";
    private static final String CONSONANTS = "bcdfghjklmnpqrstvwxyz";
    private static final String DIGITS = "0123456789";

    private Misspell() {
    }

    /**
     * {@code name} with one character swapped for a different one of the same kind: a vowel for another vowel, a
     * consonant for another consonant (same case), or a digit for another digit if the name has no letters.
     */
    public static String of(String name, Random random) {
        List<Integer> letters = new ArrayList<>();
        List<Integer> digits = new ArrayList<>();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isLetter(c) && (VOWELS.indexOf(Character.toLowerCase(c)) >= 0
                    || CONSONANTS.indexOf(Character.toLowerCase(c)) >= 0)) {
                letters.add(i);
            } else if (Character.isDigit(c)) {
                digits.add(i);
            }
        }
        List<Integer> options = letters.isEmpty() ? digits : letters;
        if (options.isEmpty()) {
            return name + "_";
        }
        int index = options.get(random.nextInt(options.size()));
        char original = name.charAt(index);
        char lower = Character.toLowerCase(original);
        String pool = Character.isDigit(original) ? DIGITS : VOWELS.indexOf(lower) >= 0 ? VOWELS : CONSONANTS;
        char replacement;
        do {
            replacement = pool.charAt(random.nextInt(pool.length()));
        } while (replacement == lower);
        if (Character.isUpperCase(original)) {
            replacement = Character.toUpperCase(replacement);
        }
        return name.substring(0, index) + replacement + name.substring(index + 1);
    }
}
