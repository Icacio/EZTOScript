package EZTOScript;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.RECT;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.IntByReference;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;

abstract class Conexion {
    protected int puerto;
    Socket socket;
    PrintWriter out;
    BufferedReader in;
    protected Frame frame;
    private final Runnable onDisconnection;
    private boolean isClosed = false;
    protected Conexion(Frame frame, Runnable onDisconnect) throws IOException {
        this.frame = frame;
        onDisconnection = onDisconnect;
        puerto = puertoLibre();
        Main.setStatus("Listo\t\t\t\t\t\t");
    }

    public final void close() {
        if (isClosed) return;
        isClosed = true;
        closeForOS();
    }

    public static Conexion getConexion(Frame fra,boolean adoptWindow,
                      String folderpath, Runnable disconnect) throws IOException {
        return (Main.osWindows)?
                new ConexionWindows(fra,adoptWindow,folderpath,disconnect):
                new ConexionMac(fra,folderpath,disconnect);
    }

    protected void disconnect() {
        if (onDisconnection!=null) {
            onDisconnection.run();
        }
    }
    public String readLine() {
        System.out.println("bucle");
        try {
            return in.readLine();
        } catch (IOException e) {
            JOptionPane.showMessageDialog(frame, "Error de comunicación con la terminal.");
            throw new RuntimeException(e);
            //return null;
        }
    }
    protected boolean send(String string) {
        if (socket == null) {
            disconnect();
            JOptionPane.showMessageDialog(frame, "No hay conexión activa.");
            return false;
        }
        out.println(string);
        return true;
    }

    public String getScreen() {
        var pantalla = new StringBuilder();
        send("Ascii()");
        String linea;
        while ((linea = readLine()) != null) {
            if (linea.equals("ok")) {
                break;
            }
            if (linea.startsWith("error"))
                return null;
            if (linea.startsWith("data: ")) {
                pantalla.append(linea.substring(6)).append("\n");
            }
        }
        /*/System.out.println("pantalla leida: ");
        //System.out.println(pantalla.toString());
        try {
            while (in.ready())
                System.out.println("basura del getScreen: " + in.readLine());
        } catch (IOException e) {
            e.printStackTrace();
        }*/
        return pantalla.toString();

    }


    public String sendAndWait(String string) {
        System.out.println("Sending: " + string);
        try {
            while (in.ready())
                System.out.println("basura: " + in.readLine());
            if (send(string)) {
                var sb = new StringBuilder();
                while (true) {
                    var salida = in.readLine();
                    if (salida.startsWith("data:"))
                        sb.append(salida.substring(6)).append('\n');
                    else if (salida.equals("ok")) {
                        System.out.println("Ok");
                        break;
                    }
                    else if (salida.startsWith("error"))
                        if (sb.toString().equals("No input field")) {

                        } else
                        //return null;
                        //else
                            System.out.println("??" + sb);
                }
                System.out.println(sb);
                return sb.toString();
            }
        } catch (IOException e) {
            JOptionPane.showMessageDialog(frame, "");
        }
        return null;
    }

    static int puertoLibre() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    /*
    private boolean ready() {
        try {
            return in.ready();
        } catch (IOException e) {
            e.printStackTrace();
        }
        return false;
    }**/

    public abstract void closeForOS();

    protected void createSocket() throws IOException {
        IOException ultimoError = null;
        for (int i = 1; i <= 5; i++) {
            try {
                socket = new Socket("127.0.0.1", puerto);
                socket.setSoTimeout(10000);

                out = new PrintWriter(socket.getOutputStream(), true);
                in = new BufferedReader(new InputStreamReader(socket.getInputStream()));

                out.println("Ascii()");
                if (out.checkError()) {
                    throw new IOException("Error al enviar comando Ascii()");
                }

                String linea;
                while ((linea = in.readLine()) != null) {
                    if (linea.equals("ok")) {
                        socket.setSoTimeout(0);
                        return;
                    }

                    if (linea.startsWith("error")) {
                        throw new IOException("Error en handshake: " + linea);
                    }
                }
                throw new EOFException("WC3270 cerró la conexión");

            } catch (IOException e) {
                ultimoError = e;

                if (socket != null) {
                    try {
                        socket.close();
                    } catch (IOException ignored) {
                    }
                }

                socket = null;
                in = null;
                out = null;

                if (i < 5) {
                    try {
                        Thread.sleep(500);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Conexión interrumpida", ex);
                    }
                }
            }
        }
        throw new IOException(
                "WC3270 no quedó preparado para recibir comandos",
                ultimoError
        );
    }

    private static class ConexionWindows extends Conexion {
        private final HWND hwnd;
        static User32 user32;
        private Timer timer;
        private final boolean adoptWindow;
        private final Canvas canvas;
        private final Rectangle ultimaPosicion = new Rectangle();
        private ScheduledExecutorService monitor;
        ComponentAdapter list = new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                if (hwnd == null) return;
                RECT rect = new RECT();
                var hwndCanvas = new HWND();
                hwndCanvas.setPointer(Native.getComponentPointer(e.getComponent()));
                user32.GetClientRect(hwndCanvas, rect);
                var w = rect.right - rect.left;
                var h = rect.bottom - rect.top;
                user32.SetWindowPos(hwnd, null, 0, 0, w, h, WinUser.SWP_NOZORDER | WinUser.SWP_NOACTIVATE);
            }
        };

        static HWND esperarVentana(String titulo, User32 user32) {
            long inicio = System.currentTimeMillis();
            while (System.currentTimeMillis() - inicio < 10000) {
                HWND hwnd = user32.FindWindow(null, titulo);
                if (hwnd != null) return hwnd;
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    Main.stopScript("Error en Conexión.");
                }
            }
            return null;
        }
        ConexionWindows(Frame f,boolean adoptWindow, String folderpath, Runnable onD) throws IOException {
            super(f,onD);
            user32 = User32.INSTANCE;
            this.adoptWindow = adoptWindow;
            var tituloUnico = "wc3270_" + System.currentTimeMillis();
            var pb = new ProcessBuilder("C:\\WINDOWS\\system32\\cmd.exe", "/c", "start", "\"\"",
                    Main.wc,"-title", tituloUnico,
                    "-xrm", "wc3270.menuBar:false",
                    "BBVAMXAACC.wc3270",
                    "-scriptport", String.valueOf(puerto)
            );
            pb.directory(new File(folderpath));
            pb.start();

            hwnd = esperarVentana(tituloUnico, user32);
            if (hwnd == null) {
                JOptionPane.showMessageDialog(f, "No se encontró la ventana");
            }
            //new Thread(()->{
            createSocket();
            //}).start();
            if (adoptWindow) {
                canvas = new Canvas();
                adoptWindow();
            } else {
                canvas = null;
                monitor();
            }
        /* sendSize(fontSize);
    }

    /*void sendSize(int size) {
        System.out.println(sendAndWait("SetFont("+ size+")"));*/
        }

        void adoptWindow() {
            ((JFrame)frame).getContentPane().add(canvas, BorderLayout.CENTER);
            // Leer tamaño físico de wc3270
            var rect = new RECT();
            user32.GetWindowRect(hwnd, rect);
            int anchoFisico = rect.right - rect.left;
            int altoFisico = rect.bottom - rect.top;

            // Factor de escala DPI
            var escala = frame.getGraphicsConfiguration()
                    .getDefaultTransform()
                    .getScaleX();
            int anchoLogico = (int) (anchoFisico / escala);
            int altoLogico = (int) (altoFisico / escala);

            canvas.setPreferredSize(new Dimension(anchoLogico, altoLogico));
            frame.revalidate();
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                System.exit(0);
            }

            // Quitar decoración de wc3270
            int estilo = user32.GetWindowLong(hwnd, WinUser.GWL_STYLE);
            estilo &= ~WinUser.WS_CAPTION;
            estilo &= ~WinUser.WS_THICKFRAME;
            user32.SetWindowLong(hwnd, WinUser.GWL_STYLE, estilo);


            canvas.addComponentListener(list);
            var hwndCanvas = new HWND();
            hwndCanvas.setPointer(Native.getComponentPointer(canvas));
            user32.SetParent(hwnd, hwndCanvas);

            // Posicionar en píxeles físicos
            user32.SetWindowPos(
                    hwnd, null,
                    0, 0,
                    (int) (canvas.getWidth() * escala),
                    (int) (canvas.getHeight() * escala),
                    WinUser.SWP_NOMOVE | WinUser.SWP_NOSIZE |
                            WinUser.SWP_NOZORDER | WinUser.SWP_SHOWWINDOW
            );
            frame.revalidate();
            timer = new Timer(16, e -> {
                if (!user32.IsWindow(hwnd)) {
                    ((Timer) e.getSource()).stop();
                    disconnect();
                }
            });
            timer.start();
        }

        public void monitor() {
            frame.pack();
            monitor = Executors.newSingleThreadScheduledExecutor();

            monitor.scheduleWithFixedDelay(() -> {
                if (user32.IsWindow(hwnd)) {
                    var r = new RECT();
                    if (user32.GetWindowRect(hwnd, r)) {
                        var tx = frame.getGraphicsConfiguration().getDefaultTransform();
                        var current = r.toRectangle();
                        if (!current.equals(ultimaPosicion)) {
                            ultimaPosicion.setBounds(current);
                            frame.setLocation((int) (current.x / tx.getScaleX()), (int) (current.y / tx.getScaleY() - (double) (frame.getHeight() * 7) / 8));
                        }
                    }
                } else {
                    frame.setSize(640, 480);
                    frame.setResizable(true);
                    monitor.shutdown();

                    disconnect();
                }
            }, 0, 16, TimeUnit.MILLISECONDS);
        }
        @Override
        public void closeForOS() {
            try {
                var pid = new IntByReference();
                User32.INSTANCE.GetWindowThreadProcessId(hwnd, pid);
                new ProcessBuilder(
                        "C:\\Windows\\System32\\taskkill.exe", "/f",
                        "/PID", String.valueOf(pid.getValue())
                ).start();
            } catch (IOException | NullPointerException ex) {
                JOptionPane.showMessageDialog(null, "No se pudo terminar el proceso WC3270, asegurate de cerrarlo con el administrador de tareas.");
            }
            if (adoptWindow) {
                ((JFrame) frame).getContentPane().getComponent(0).removeComponentListener(list);
                timer.stop();
            }
        }
    }
    private static class ConexionMac extends Conexion {
        private final int windowId;
        private final ScheduledExecutorService monitor =
                Executors.newSingleThreadScheduledExecutor();
        private volatile boolean cerrando = false;

        private static final int ESPERA_MOVIMIENTO = 800;
        private static final int DURACION_ANIMACION = 300;

        private volatile long ultimoMovimiento = 0;

        private Rectangle ultimaPosicionTerminal;
        private Rectangle destinoPendiente;

        private Timer animacion;

        ConexionMac(Frame f, String folderpath, Runnable onD) throws IOException {
            super(f,onD);
            String comando =
                    "'" + Main.wc.replace("'", "'\\''") + "'" +
                            " -defaultfgbg " +
                            " -keymap '" + folderpath + "/BBVAMXkm.mac'" +
                            " -xrm 'c3270.metaEscape: false'" +
                            " -xrm 'c3270.model: 4'" +
                            " -xrm 'c3270.codePage: bracket'" +
                            " -scriptport " + puerto +
                            " 'Y:150.100.246.130'";


            String script =
                    "tell application \"System Events\"\n" +
                            "    set terminalAbierta to " +
                            "(exists process \"Terminal\")\n" +
                            "end tell\n" +

                            "tell application \"Terminal\"\n" +
                            "    if terminalAbierta then\n" +
                            "        set nuevaPestana to do script " +
                            appleScriptString(comando) + "\n" +
                            "    else\n" +
                            "        activate\n" +
                            "        set nuevaPestana to do script " +
                            appleScriptString(comando) +
                            " in front window\n" +
                            "    end if\n" +

                            "    set nuevaVentana to first window whose " +
                            "selected tab is nuevaPestana\n" +
                            "    set identificador to id of nuevaVentana\n" +
                            "    activate\n" +
                            "    return identificador as text\n" +
                            "end tell";

            var proceso = new ProcessBuilder(
                    "/usr/bin/osascript", "-e", script
            ).redirectErrorStream(true).start();
            try {
                String resultado = new String(
                        proceso.getInputStream().readAllBytes()
                ).trim();

                int exitCode = proceso.waitFor();


                if (exitCode != 0) {
                    System.out.println("AppleScript salida: " + resultado);
                    System.out.println("AppleScript exitCode: " + exitCode);
                    throw new IOException(
                            "Error de AppleScript: " + resultado
                    );
                }

                windowId = Integer.parseInt(resultado);

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Operación interrumpida", e);
            }

            createSocket();
            var height = frame.getPreferredSize().height;
            frame.setSize(frame.getWidth(), height);
            monitor();
        }


        @Override
        public void closeForOS() {
            cerrando = true;
            monitor.shutdownNow();

            SwingUtilities.invokeLater(() -> {
                if (animacion != null) {
                    animacion.stop();
                }
            });
            send("Close()");
            try {
                if (socket != null) {
                    socket.close();
                }
            } catch (IOException e) {
                e.printStackTrace();
            }

            send("Quit()");
            // Cerrar solamente nuestra ventana de Terminal
            String script =
                    "tell application \"Terminal\"\n" +
                            "    if exists window id " + windowId + " then\n" +
                            "        close window id " + windowId + "\n" +
                            "    end if\n" +
                            "end tell";

            try {
                new ProcessBuilder(
                        "/usr/bin/osascript",
                        "-e", script
                ).start();

            } catch (IOException e) {
                System.err.println(
                        "No se pudo cerrar Terminal: " + e.getMessage()
                );
            }
        }

        private void monitor() {
            monitor.scheduleWithFixedDelay(() -> {
                if (cerrando) return;

                try {
                    Rectangle bounds = obtenerBounds();
                    long ahora = System.currentTimeMillis();

                    if (!bounds.equals(ultimaPosicionTerminal)) {
                        ultimaPosicionTerminal = new Rectangle(bounds);
                        ultimoMovimiento = ahora;
                        destinoPendiente = new Rectangle(bounds);

                        SwingUtilities.invokeLater(() -> {
                            if (animacion != null) {
                                animacion.stop();
                            }
                        });

                        return;
                    }

                    if (destinoPendiente != null &&
                            ahora - ultimoMovimiento >= ESPERA_MOVIMIENTO) {

                        Rectangle destino =
                                new Rectangle(destinoPendiente);

                        destinoPendiente = null;

                        SwingUtilities.invokeLater(() -> {
                            if (!cerrando && frame.isDisplayable()) {
                                deslizarVentana(destino);
                            }
                        });
                    }

                } catch (IOException e) {
                    if (cerrando) return;

                    cerrando = true;
                    monitor.shutdown();

                    SwingUtilities.invokeLater(() -> {
                        if (animacion != null) {
                            animacion.stop();
                        }

                        frame.setSize(640, 480);
                        frame.setResizable(true);
                        disconnect();
                    });
                }

            }, 0, 100, TimeUnit.MILLISECONDS);
        }

        private void deslizarVentana(Rectangle bounds) {
            if (animacion != null) {
                animacion.stop();
            }

            int anchoTerminal = bounds.width;
            if (frame.getWidth() != anchoTerminal) {
                frame.setSize(anchoTerminal, frame.getHeight());
            }

            Point inicio = frame.getLocation();

            int destinoX = bounds.x;
            int destinoY = bounds.y
                    - frame.getHeight();

            int distanciaX = destinoX - inicio.x;
            int distanciaY = destinoY - inicio.y;

            if (distanciaX == 0 && distanciaY == 0) {
                return;
            }

            long inicioTiempo = System.nanoTime();

            animacion = new Timer(16, e -> {

                double transcurrido =
                        (System.nanoTime() - inicioTiempo) / 1_000_000.0;

                double t = Math.min(
                        1.0,
                        transcurrido / DURACION_ANIMACION
                );

                // Ease-out cúbico
                double suavizado = 1 - Math.pow(1 - t, 3);

                int x = inicio.x +
                        (int) Math.round(distanciaX * suavizado);

                int y = inicio.y +
                        (int) Math.round(distanciaY * suavizado);

                frame.setLocation(x, y);

                if (t >= 1.0) {
                    ((Timer) e.getSource()).stop();

                    frame.setLocation(destinoX, destinoY);
                }
            });

            animacion.setCoalesce(true);
            animacion.start();
        }

        private Rectangle obtenerBounds() throws IOException {
            var proceso = new ProcessBuilder(
                    "/usr/bin/osascript", "-e", "tell application \"Terminal\"\n" +
                    "    set b to bounds of window id " + windowId + "\n" +
                    "    return (item 1 of b as text) & \",\" & " +
                    "(item 2 of b as text) & \",\" & " +
                    "(item 3 of b as text) & \",\" & " +
                    "(item 4 of b as text)\n" +
                    "end tell"
            ).start();

            try {
                String resultado = new String(
                        proceso.getInputStream().readAllBytes()
                ).trim();

                int codigo = proceso.waitFor();

                if (codigo != 0) {
                    throw new IOException(
                            "No se pudo consultar la ventana " + windowId
                    );
                }

                String[] valores = resultado.split(",");

                if (valores.length != 4) {
                    throw new IOException(
                            "Bounds inválidos: " + resultado
                    );
                }

                int x1 = Integer.parseInt(valores[0].trim());
                int y1 = Integer.parseInt(valores[1].trim());
                int x2 = Integer.parseInt(valores[2].trim());
                int y2 = Integer.parseInt(valores[3].trim());

                return new Rectangle(
                        x1, y1, x2 - x1, y2 - y1
                );

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Consulta interrumpida", e);
            }
        }

        private static String appleScriptString(String texto) {
            return "\"" + texto
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"") + "\"";
        }
    }
}