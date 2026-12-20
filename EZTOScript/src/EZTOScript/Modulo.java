package EZTOScript;

import org.jetbrains.annotations.NotNull;
import pluginapi.Context;
import pluginapi.PluginModule;
import pluginapi.ScriptException;

import java.io.File;
import java.lang.reflect.InvocationTargetException;

public class Modulo implements PluginModule {

    private PluginModule lazyModule;
    private final String modName;
    private final File file;
    private final boolean isJar;

    private final String className;

    Modulo(Object o, File file) {
        var e = (PluginModule) o;
        modName = e.getName();
        className = o.getClass().getName();
        if (file.isDirectory())
            throw new IllegalArgumentException(file.getName());
        isJar = (file.getName().endsWith(".jar"));
        if (!isJar&&!file.getName().endsWith(".class"))
            throw new IllegalArgumentException(file.getName());
        this.file = file;
    }

    @Override
    public void interrupt() {
        lazyModule.interrupt();
    }

    @Override
    public void run(Context context) throws ScriptException {
        context.setStatus("Cargándo módulo...");
        //new Thread(()-> {
            BytesClassLoader loader;
            loader = new BytesClassLoader(file, PluginModule.class.getClassLoader());
            try {
                lazyModule = (PluginModule) Class.
                        forName(className, false, loader)
                        .getDeclaredConstructor().newInstance();
            } catch (ClassNotFoundException | InvocationTargetException
                     | InstantiationException | IllegalAccessException |
                     NoSuchMethodException e) {
                context.setStatus("Error en módulo: " + e.getLocalizedMessage());
                context.finish();
                return;
            }
            lazyModule.run(context);
        //}).start();
    }

    @Override
    public String getName() {
        return modName;
    }
}
