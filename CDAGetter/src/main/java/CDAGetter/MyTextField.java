package CDAGetter;

import java.awt.*;
import java.awt.event.TextEvent;
import java.awt.event.TextListener;

public class MyTextField extends TextField implements TextListener {
    private String previousText;
    MyTextField() {
        super("0,0,0");
        addTextListener(this);
        previousText = "0,0,0";
    }
    @Override
    public void textValueChanged(TextEvent e) {
        if (getText().matches("(\\d*),(\\d*),(\\d*)"))
            previousText = getText();
        else
            setText(previousText);
    }
}
