package app.tinydictate;

import static org.junit.Assert.*;

import org.junit.Test;

public class TextTest {
    @Test public void clean() {
        assertEquals("I think so.", Text.clean("Um, I think so."));
        assertEquals("So, yes.", Text.clean("So, um, yes."));
        assertEquals("Okay. The plan works.", Text.clean("Okay. Uh, the plan works."));
        assertEquals("I think.", Text.clean("I think, um."));
        assertEquals("Hello, there", Text.clean("Hello, there"));
        assertEquals("Hello,", Text.clean("Hello,"));
        assertEquals("Thank you", Text.clean("Thank you..."));
        assertEquals("", Text.clean("Um..."));
        assertEquals("Uh-huh, the umbrella hummed.", Text.clean("Uh-huh, the umbrella hummed."));
        assertEquals("नमस्ते, आप कैसे हैं?", Text.clean("नमस्ते, आप कैसे हैं?"));
    }

    @Test public void spaced() {
        assertEquals("Hi", Text.spaced("Hi", (char) 0));
        assertEquals("Hi", Text.spaced("Hi", '\n'));
        assertEquals("Hi", Text.spaced("Hi", '('));
        assertEquals(" Hi", Text.spaced("Hi", '.'));
    }

    @Test public void english() {
        assertTrue(Text.isEnglish("Send me the file."));
        assertTrue(Text.isEnglish(""));
        assertTrue(Text.isEnglish("I met राहुल in the office on Monday to discuss the budget."));
        assertFalse(Text.isEnglish("कल meeting है."));
        assertFalse(Text.isEnglish("यह ठीक है."));
    }

    @Test public void passwords() {
        assertTrue(Text.isPassword(0x81));
        assertTrue(Text.isPassword(0xe1));
        assertTrue(Text.isPassword(0x12));
        assertFalse(Text.isPassword(0x1));
        assertFalse(Text.isPassword(0x21)); // e-mail address
    }
}
