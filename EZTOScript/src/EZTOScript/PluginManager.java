package EZTOScript;
import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;
import pluginapi.PluginModule;

class PluginManager {

    public static List<PluginModule> loadAll(String carpetaPlugins) {
        var resultado = new ArrayList<PluginModule>();
        File dir = new File(carpetaPlugins);
        File[] entradas = dir.listFiles();
        if (entradas == null) return resultado;

        List<File> clasesSueltas = new ArrayList<>();
        List<File> jars = new ArrayList<>();

        for (File f : entradas) {
            if (f.getName().endsWith(".class")) clasesSueltas.add(f);
            else if (f.getName().endsWith(".jar")) jars.add(f);
        }

        resultado.addAll(cargarClasesSueltas(dir, clasesSueltas));
        for (File jar : jars) {
            resultado.addAll(cargarJar(jar));
        }
        return resultado;
    }

    // --- Caso A: .class sueltos, un solo classloader compartido
    // para toda la carpeta (así pueden referenciarse entre sí) ---
    private static List<PluginModule> cargarClasesSueltas(File dir, List<File> archivos) {
        List<PluginModule> plugins = new ArrayList<>();
        if (archivos.isEmpty()) return plugins;

        try {
            URL[] urls = { dir.toURI().toURL() };
            URLClassLoader cl = new URLClassLoader(urls, PluginManager.class.getClassLoader());

            for (File archivo : archivos) {
                String nombreClase = archivo.getName().replace(".class", "");
                try {
                    Class<?> clase = Class.forName(nombreClase, true, cl);
                    if (PluginModule.class.isAssignableFrom(clase)
                            && !clase.isInterface()
                            && PluginModule.class != clase) {
                        plugins.add((PluginModule) clase.getDeclaredConstructor().newInstance());
                    }
                } catch (Throwable e) {
                    System.err.println("No se pudo cargar " + nombreClase + ": " + e);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return plugins;
    }

    // --- Caso B: .jar completo, classloader aislado por jar
    // + ServiceLoader para descubrir el/los servicios declarados ---
    private static List<PluginModule> cargarJar(File jar) {
        List<PluginModule> plugins = new ArrayList<>();
        try {
            URL[] urls = { jar.toURI().toURL() };
            URLClassLoader cl = new URLClassLoader(urls, PluginManager.class.getClassLoader());

            ServiceLoader<PluginModule> servicios = ServiceLoader.load(PluginModule.class, cl);
            for (PluginModule p : servicios) {
                plugins.add(p);
            }

            if (!servicios.iterator().hasNext()) {
                System.err.println("Aviso: " + jar.getName()
                        + " no declara ningún servicio en META-INF/services/Plugin");
            }
        } catch (Exception e) {
            System.err.println("No se pudo cargar el jar " + jar.getName() + ": " + e);
        }
        return plugins;
    }
}
