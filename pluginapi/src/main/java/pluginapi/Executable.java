package pluginapi;


public interface Executable {
    void interrupt();
    void run(Context context) throws ScriptException;

}
