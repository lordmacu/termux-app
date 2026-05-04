package com.termux.app.terminal.io;

public class TextMacro {

    public String id;
    /** Short label shown on the button. */
    public String label;
    /** Text sent to the terminal when the button is pressed. */
    public String text;
    /** If true, append carriage return (\r) after the text. */
    public boolean sendEnter;

    public TextMacro() {}

    public TextMacro(String id, String label, String text, boolean sendEnter) {
        this.id = id;
        this.label = label;
        this.text = text;
        this.sendEnter = sendEnter;
    }
}
