package me.sirsz.blockedrooms.game;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MisspellTest {

    @Test
    void exactlyOneCharacterChanges() {
        Random random = new Random(1);
        for (String name : new String[]{"Claude", "Tester", "xX_Gamer_Xx", "Notch", "ab1", "a_b"}) {
            for (int i = 0; i < 200; i++) {
                String wrong = Misspell.of(name, random);
                assertEquals(name.length(), wrong.length());
                assertNotEquals(name, wrong);
                int differences = 0;
                for (int c = 0; c < name.length(); c++) {
                    if (name.charAt(c) != wrong.charAt(c)) {
                        differences++;
                        // Same kind and case
                        assertEquals(Character.isUpperCase(name.charAt(c)), Character.isUpperCase(wrong.charAt(c)));
                        assertTrue(Character.isLetter(name.charAt(c)) == Character.isLetter(wrong.charAt(c)));
                        assertTrue(isVowel(name.charAt(c)) == isVowel(wrong.charAt(c)));
                    }
                }
                assertEquals(1, differences, name + " -> " + wrong);
            }
        }
    }

    @Test
    void digitsOnlyWhenThereAreNoLetters() {
        Random random = new Random(2);
        for (int i = 0; i < 100; i++) {
            String wrong = Misspell.of("1234", random);
            assertEquals(4, wrong.length());
            assertNotEquals("1234", wrong);
            assertTrue(wrong.chars().allMatch(Character::isDigit));
        }
    }

    private static boolean isVowel(char c) {
        return "aeiou".indexOf(Character.toLowerCase(c)) >= 0;
    }
}
