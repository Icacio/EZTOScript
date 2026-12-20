package EZTOScript;

import pluginapi.*;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

public class Main extends WindowAdapter {
    public static final String EZTOScript = "EZTOScript";
    static Conexion connection;
    static Frame frame = new Frame(EZTOScript);
    static MenuItem connect;
    private static Label status;
    static final Menu menuScripts = new Menu("Scripts\t\t\t\t\t");
    static final Menu menuModules = new Menu("Módulos");
    private static final MenuItem cancelScript = new MenuItem("Cancelar script");
    static Path path;
    static boolean adoptWindow = true;
    private static Executable runningScript;
    static boolean osWindows = System.getProperty("os.name").toLowerCase().contains("win");
    final static Path roaming = Paths.get(osWindows?
            System.getenv("APPDATA"):System.getProperty("user.home"),"EZTOScript");
    static String wc = (osWindows)?"C:\\Program Files\\wc3270\\wc3270.exe":System.getProperty("user.home")+"/x3270/bin/c3270";
    static String folderpath = (osWindows)?"C:\\WC3270\\wc3270":roaming.toString();
    final static String ADOPT_WINDOW = "--noAdoptWindow";
    static URLClassLoader runningloader;
    static final LinkedHashMap<String, String> rec = new LinkedHashMap<>();
    public static void main(String[] args) {
        String scriptOnStartup = null;
        boolean isNextWC = false;
        boolean isNextFolderPath = false;
        for (var arg : args) {
            switch(arg) {
                case ADOPT_WINDOW:
                    adoptWindow = false;
                break;
                case "--WC":
                    isNextWC = true;
                break;
                case "--FP":
                    isNextFolderPath = true;
                break;
                default:
                    if (isNextWC) {
                        wc = arg;
                        isNextWC = false;
                    } else if (isNextFolderPath) {
                        folderpath = arg;
                        isNextFolderPath = false;
                    } else {
                        scriptOnStartup = arg;
                    }
            }
        }
        path = roaming.resolve("config.txt");
        if (osWindows&&adoptWindow) {
            frame = new JFrame(EZTOScript);
        }
        status = new Label("Ok\t\t\t\t\t\t");
        status.setAlignment(Label.CENTER);
        frame.add(status,BorderLayout.SOUTH);
        var menuBar = new MenuBar();
        var host = new Menu("Host");
        connect = new MenuItem("Conectar\t\t\t\t\t");
        connect.addActionListener(Main::switchStatus);
        host.add(connect);
        loadRecents();
        host.add(menuScripts);
        host.add(cancelScript);
        cancelScript.addActionListener(Main::stopScript);
        cancelScript.setEnabled(false);
        menuBar.add(host);
        frame.setMenuBar(menuBar);
        var listener = new Main();
        frame.addWindowListener(listener);
        menuModules.setEnabled(false);
        host.add(menuModules);
        loadModules();
        frame.pack();
        var d = Toolkit.getDefaultToolkit().getScreenSize();
        frame.setSize(d.width*3/4,d.height*3/4);
        frame.setVisible(true);
        if (scriptOnStartup!=null) {
            runScript(scriptOnStartup);
        }
        var scanner = new Scanner(System.in);
        while (true) {
            String line = scanner.nextLine();
            if (line.isEmpty()) continue;
            if (line.startsWith("DS:")) {
                connection.send(line.substring(3));
                try {
                    System.out.println(connection.in.readLine());
                } catch (IOException e) {
                    e.printStackTrace();
                }
            } else
                try {
                    new Script(new String[]{line},null).run(context);
                } catch (ScriptException e) {
                    System.out.println(e.getMessage());
                    e.printStackTrace();
                }
        }
    }



    static final Context context = new Context() {
        @Override
        public Frame getMainWindow() {
            return Main.frame;
        }

        @Override
        public String readScreen() {
            if (connection!=null) {
                return connection.getScreen();
            } return null;
        }

        @Override
        public Executable buildScript(String[] lines, Context c, String[] filename) throws ScriptException {
            return new Script(lines, filename);
        }

        @Override
        public void finish() {
            enableScripts("El modulo se detuvo");
            try {
                runningloader.close();
                runningloader = null;
            } catch (NullPointerException|IOException e) {
                setStatus("Finished");
            }
        }

        @Override
        public void setStatus(String s) {
            Main.setStatus(s);
        }

        @Override
        public String sendAndWait(String s) {
            if (!s.equals("connect"))
                return connection.sendAndWait(s);
            addTerminal();
            return null;
        }
        @Override
        public boolean isAlive() {
            return connection!=null;
        }

    };

    static void setStatus(String s) {
        status.setText(s);
    }

    private static void loadModules() {
         var path = roaming.resolve("mods");
         var modulosCargados = new ArrayList<PluginModule>();
         var dir = path.toFile();
         if (dir.isDirectory()) {
             var files = dir.listFiles((i)->i.getName().endsWith(".class"));
             if (files!=null) {
                 for (var file : files) {
                     var className = file.getName().replace(".class","");
                     System.out.println("file is " + className);
                     var loader = new BytesClassLoader(dir, PluginModule.class.getClassLoader());
                     try {
                         System.out.println("exists?");
                         var clase = Class.forName(className,false,loader);
                         if (PluginModule.class.isAssignableFrom(clase)) {
                             var instance = clase.getDeclaredConstructor().newInstance();
                             modulosCargados.add(new Modulo(instance,file));
                         }
                     } catch (NoSuchMethodException | ClassNotFoundException | InstantiationException |
                              IllegalAccessException | InvocationTargetException ignored) {

                     }
                 }
             }
             files = dir.listFiles((i)->i.getName().endsWith(".jar"));
             if (files!=null) {
                 for (var file : files) {
                     try {
                         var loader = new BytesClassLoader(file, PluginModule.class.getClassLoader());
                         ServiceLoader.load(PluginModule.class, loader).forEach((mod) ->
                                 modulosCargados.add(new Modulo(mod, file))
                         );
                         ServiceLoader.load(ModuleProvider.class,loader)
                                 .forEach((provider)->modulosCargados.addAll(Arrays.asList(provider.loadModules())));
                     } catch (ServiceConfigurationError e) {
                         e.printStackTrace();
                     }
                 }
             }

         }
         if (modulosCargados.isEmpty()) {
             noModules();
             return;
         }
         for (var mod : modulosCargados) {
             Main.menuModules.add(new MenuItem(mod.getName())).addActionListener((e) ->{
                 disableScripts(mod);
                 new Thread(() -> {
                     try {
                         mod.run(context);
                     } catch (ScriptException e1) {
                         setStatus(e1.getMessage());
                         throw new RuntimeException(e1);
                     }
                 }).start();
             });
         }
    }

    private static void noModules() {
        Main.menuModules.add(new MenuItem("No modules")).setEnabled(false);
    }

    static void stopScript(ActionEvent actionEvent) {
        stopScript();
    }
    static void stopScript() {
        stopScript("Script detenido.");
    }
    static void stopScript(String label) {
        if (runningScript!=null) {
            runningScript.interrupt();
            runningScript = null;
        }
        enableScripts(label);
    }
    public static void enableScripts(String label) {
        cancelScript.setEnabled(false);
        menuScripts.setEnabled(true);
        menuModules.setEnabled(true);
        status.setText(label);
        runningScript = null;
    }
    private static void disableScripts(Executable script) {
        runningScript = script;
        cancelScript.setEnabled(true);
        menuScripts.setEnabled(false);
        menuModules.setEnabled(false);
        menuModules.setEnabled(false);
    }

    private static void loadRecents() {
        File file = path.toFile();
        if (file.exists()) {
            try (var br = new BufferedReader(new FileReader(file))) {
                String line;
                var i = 0;

                while ((line = br.readLine()) != null && i < 10) {
                    int separador = line.lastIndexOf(',');
                    if (separador <= 0) continue;
                    String ruta = line.substring(0, separador);
                    String nombre = line.substring(separador + 1);
                    Path archivo = Paths.get(ruta);
                    if (archivo.isAbsolute()
                            && Files.isRegularFile(archivo)
                            && Files.isReadable(archivo)) {
                        rec.put(nombre, ruta);
                        i++;
                    }
                }
            } catch (IOException e) {
                JOptionPane.showMessageDialog(frame,"Error en archivo");
                //e.printStackTrace();
            }
        }
        updateMenuScripts();
    }

    private static void runScript(String s) {
        try (var br = new BufferedReader(new FileReader(s))) {
            String line;
            var arraylist = new ArrayList<String>();
            while((line = br.readLine())!=null) {
               arraylist.add(line);
            }
            if (!arraylist.isEmpty()) {
                var arr = new String[arraylist.size()];
                if (runningScript!=null)
                    runningScript.interrupt();
                var parents = new String[] {s};
                var script = new Script(arraylist.toArray(arr), parents);
                disableScripts(script);
                script.start(context);
            } else {
                JOptionPane.showMessageDialog(frame,"Script vacío");
            }

        } catch (IOException e) {
            //e.printStackTrace();
            JOptionPane.showMessageDialog(frame,"Error al leer script.");
        } catch (ScriptException e) {
            JOptionPane.showMessageDialog(frame,e.getMessage());
        }
    }

    private static void browse() {
        var dialog = new FileDialog(frame,"Select script file name");
        dialog.setFile("*.txt");
        dialog.setVisible(true);
        var name = dialog.getFile();
        if (name == null) return;
        var dir = dialog.getDirectory()+name;
        rec.remove(name,dir);
        rec.put(name, dir);
        try (var br = new BufferedWriter(new FileWriter(path.toFile()))) {
            for (var entry : rec.entrySet()) {
                br.write(entry.getValue() + "," + entry.getKey() + "\n");
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        updateMenuScripts();
        runScript(dir);
    }

    private static void updateMenuScripts() {
        menuScripts.removeAll();


        int i = 0;

        for (var entry : rec.entrySet()) {
            String name = entry.getKey();
            String dir = entry.getValue();

            var menuItem = new MenuItem(name);
            menuItem.addActionListener((e) -> runScript(dir));
            menuScripts.add(menuItem);

            if (++i >= 10) break;
        }

        var browse = new MenuItem("Browse");
        browse.addActionListener((e) -> browse());
        menuScripts.add(browse);
    }

    public static void switchStatus(ActionEvent e) {
        if (connection==null) {
            new Thread(Main::addTerminal).start();
        } else {
            disconnect();
        }
    }

    public static void addTerminal() {
        if (connection==null)
        try {
            connection =
                Conexion.getConexion(frame,adoptWindow,folderpath,Main::disconnect);
            connect.setLabel("Desconectar");
            menuModules.setEnabled(true);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(frame, "No se pudo abrir la terminal 3270");
            ex.printStackTrace();
        }
        else {
            lanzarNuevo();
        }
    }
    static void disconnect() {
        if (connection!=null) {
            connection.close();
        }
        connection = null;
        menuModules.setEnabled(false);
        connect.setLabel("Conectar");
        stopScript("Terminal desconectada.");
    }

    private static void lanzarNuevo() {
        System.out.println("lanzarNuevo");
        if (connection!=null)
            connection.close();
        connection = null;
        addTerminal();
    }

    public static void endScript() {
        runningScript = null;
        enableScripts("Script finalizado");
    }


    @Override
    public void windowClosing(WindowEvent e) {
        try {
            if (connection != null)
                connection.close();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(frame,"Conexión cerrada");
            //ex.printStackTrace();
        }
        System.exit(0);
    }
}