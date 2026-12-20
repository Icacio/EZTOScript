package pluginapi;


import java.awt.*;
import java.io.IOException;

public interface Context {
    //Ventana principal para eventos o componentes AWT.
    Frame getMainWindow();

    //Devuelve la pantalla completa del terminal 3270 dividida por '\n'
    String readScreen();

    Executable buildScript(String[] lines, Context c, String[] filename) throws ScriptException;

    //Acción a realizar cuando termina un módulo (notificar al flujo principal)
    void finish();

    //Estatus visible para el usuario
    void setStatus(String s);


    //comunicación con la terminal, envía un comando y bloquea hasta recibir la respuesta completa ya procesada (sin prefijo data)
    String sendAndWait(String s);

    //Devuelve si hay una conexion activa
    boolean isAlive();
}
