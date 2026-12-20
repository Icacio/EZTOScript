package pluginapi;

import java.awt.*;

public abstract class MyContext implements Context {
    private final Context delegate;

    protected MyContext(Context delegate) {
        this.delegate = delegate;
    }

    @Override
    public Frame getMainWindow() {
        return delegate.getMainWindow();
    }

    @Override
    public String readScreen() {
        return delegate.readScreen();
    }

    @Override
    public Executable buildScript(String[] lines, Context context,String[] name) throws ScriptException {
        return delegate.buildScript(lines, context, name);
    }

    @Override
    public void finish() {
        delegate.finish();
    }

    @Override
    public void setStatus(String s) {
        delegate.setStatus(s);
    }

    @Override
    public String sendAndWait(String s) {
        return delegate.sendAndWait(s);
    }

    @Override
    public boolean isAlive() {
        return delegate.isAlive();
    }
}
