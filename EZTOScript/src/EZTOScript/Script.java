package EZTOScript;

import pluginapi.Context;
import pluginapi.Executable;
import pluginapi.ScriptException;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.regex.Pattern;

public class Script implements Executable {
    HashMap <String,Integer> labels = new HashMap<>();
    HashMap <String,String> variables = new HashMap<>();
    HashMap <String,Script> childScripts = new HashMap();
    String[] script;
    private int lineCurrent;
    private volatile boolean isRunning;
    Thread thread = null;
    Context context;

    public Script(String [] lines,String[] parentNames) throws ScriptException {
        if (lines.length==1&&lines[0].isEmpty())
            script = new String[0];
        else
            script = lines;
        for(int i = 0; i < lines.length;i++) {
            if (isLabel(lines[i])) {
                labels.put(lines[i],i);
            } else if (lines[i].startsWith("include")) {
                var scriptRead = getParsedString(lines[i].substring("include".length()));
                if (scriptRead.startsWith("C:\\")) {
                    scriptRead = scriptRead.replace("C:\\","/").replace("\\","/");
                    lines[i] = lines[i].replace("C:\\","/").replace("\\","/");
                } else System.out.println(scriptRead);
                try (var br = new BufferedReader(new FileReader(scriptRead))) {
                    String line;
                    var arraylist = new ArrayList<String>();
                    while((line = br.readLine())!=null) {
                        arraylist.add(line);
                    }
                    if (!arraylist.isEmpty()) {
                        var arr = new String[arraylist.size()];
                        String[] scriptParents;
                        if (parentNames!=null) {
                            scriptParents = new String[parentNames.length+1];
                            System.arraycopy(parentNames, 0, scriptParents, 0, parentNames.length);
                            scriptParents[parentNames.length] = scriptRead;
                        } else {
                            scriptParents = new String[]{scriptRead};
                        }
                        var script = new Script(arraylist.toArray(arr), scriptParents);
                        childScripts.put(scriptRead,script);
                    } else {
                        throw new ScriptException("Script " + scriptRead + " vacío");
                    }
                } catch (IOException e) {
                    e.printStackTrace();
                    throw new ScriptException("Error al leer script. Verifique que el archivo sea legible y tenga permisos:\n"+scriptRead);
                }
            }
        }
    }

    public synchronized void start(Context c) {
        context = c;
        if (isRunning) {
            throw new RuntimeException("Script already running!");
        }
        thread = new Thread(this::runOnThread);
        isRunning = true;
        thread.start();
    }

    private void runOnThread() {
        try {
            run(context);
        } catch (ScriptException e) {
            JOptionPane.showMessageDialog(context.getMainWindow(),"Error durante el script:\n"
                    +e.getLocalizedMessage()
                    +"\nEn línea:" +lineCurrent);
            //e.printStackTrace();
        }
        isRunning = false;
        thread = null;
    }

    @Override
    public void run(Context context) throws ScriptException {
        this.context = context;
        try {
            runP();
        } catch (ScriptException e) {
            context.setStatus("Error en Script: " + e.getLocalizedMessage());
        }
        context.finish();
    }
    private void runP() throws ScriptException {
        if (thread==null)
            isRunning = true;
        lineCurrent = 0;
        variables.clear();
        while (isRunning&&lineCurrent < script.length) {
            parse(script[lineCurrent++]);
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                isRunning = false;
            }
        }
    }

    private void stop() {
        isRunning = false;
    }
    public void parse(String line) throws ScriptException {
        if (isLabel(line))
            return;
        var text = "Running line "+(lineCurrent)+" "+((line.length()>30)?
                line.substring(0,30)+"...":
                line);
        var askfor = "askfor";
        while (line.toLowerCase().contains(askfor)) {
            var queue = new ArrayDeque<String>();
            var sub = unpack(line);
            var parentesis = false;
            if (sub!=null) {
                parentesis = true;
            } else {
                var in = line.toLowerCase().indexOf(askfor);
                sub = line.substring(in + 6);
            }
            for(var arg:sub.split(",")) {
                queue.add(getParsedString(arg));
            }
            var last = queue.getLast();
            var texto = queue.poll();
            var dia = new Dialog(context.getMainWindow(),askfor,true);
            dia.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(WindowEvent e ){
                    stop();
                    dia.dispose();
                }
            });
            dia.add(new Label(texto),BorderLayout.NORTH);
            var panel = new Panel();
            dia.add(panel);
            var tf = new TextField();
            var next = queue.peek();
            if (next!=null&&next.equals("password")) {
                queue.poll();
                tf.setEchoChar('*');
            }
            var btn = new Button("Aceptar");
            next = queue.peek();
            String assignation = null;
            if (next!=null) {
                if (next.startsWith("$")) {
                    assignation = next;
                    queue.poll();
                }
                next = queue.poll();
                if (next!=null&&!next.startsWith("$")&&!next.startsWith("WindowPos")) {
                    tf.setText(next);
                }
            }
            tf.setColumns(20);
            panel.add(tf);
            panel.add(btn);
            ActionListener al = (e)-> dia.dispose();
            tf.addActionListener(al);
            btn.addActionListener(al);
            dia.pack();
            dia.setVisible(true);
            if (!isRunning)
                return;
            var inputedText = tf.getText();
            if (line.toLowerCase().startsWith(askfor)) {
                if (assignation==null)
                    line = "type "+inputedText;
                else {
                    variables.put(assignation, inputedText);
                    line = null;
                    break;
                }
            } else {
                var jjj = line.toLowerCase().indexOf(askfor);
                if (parentesis) {
                    if (assignation!=null)
                        variables.put(assignation,inputedText);
                    var iof = line.substring(0,jjj);
                    line = iof
                           +inputedText
                           +line.substring(line.indexOf(')')+1);
                } else {
                    line = line.substring(0,jjj)
                            +inputedText
                            +line.substring(line.indexOf(last)+last.length());
                }

            }
        }

        if(line==null) return;
        line = line.trim();
        String linea = line;
        if (line.startsWith("$"))
            linea = line.substring(1);
        while(linea.contains("$")) {
            var matcher = Pattern.compile("(\\$[a-zA-Z]+)").matcher(linea);
            if (matcher.find()) {
                var variable = matcher.group(1);
                linea = linea.substring(0, matcher.start())
                        + variables.get(variable)
                        + linea.substring(matcher.end());
            } else throw new ScriptException("No variable found after $");
        }

        line = (line.startsWith("$"))?"$"+linea:linea;

        if (isVariable(line))
            return;
        context.setStatus(text);
        var i = line.indexOf(' ');
        if (i ==-1) i = line.indexOf('\t');
        var cmd = (i==-1)?line:line.substring(0,i);
        cmd = cmd.toLowerCase();
        var arg = line.substring(i+1).trim();
        switch(cmd) {
            case "waitfor":
                waitformany(getParsedString(arg));
            return;
            case "include":
                childScripts.get(getParsedString(arg)).run(context);
            return;
            case "wait":
                var tiempo = Integer.parseInt(arg);
                try {
                    Thread.sleep(tiempo);
                } catch (InterruptedException e) {
                    isRunning = false;
                }
                return;
            case "key":
                if (arg.startsWith("PF")) {
                    cmd = "PF(" + arg.substring(2) + ")";
                }
                else {
                    switch (arg.toLowerCase()) {
                        case "enter":
                            cmd = "Enter()";

                            break;
                        case "clear":
                            cmd = "Clear()";
                            break;
                        case "tab":
                            cmd = "Tab()";
                            break;
                        default:
                            throw new ScriptException("Unrecognized key \""+arg+"\"");
                    }
                }
                var res = context.sendAndWait(cmd);
                if (res == null) {
                    isRunning = false;
                }
            return;
            case "goto":
                var next = labels.get(arg);
                if (next == null) {
                    next = labels.get(arg.substring(0,arg.length()-1));
                    if (next == null)
                        throw new ScriptException("Etiqueta \""+arg+"\" no existe");
                }
                lineCurrent = next;
            return;
            case "connect":
                if (!context.isAlive())
                    context.sendAndWait("connect");
            return;
            case "type":
                context.sendAndWait("String(\""+getParsedString(arg)+"\")");
            return;
            case "cursorto":
                i = arg.indexOf(',');
                if (i < 0)
                    throw new ScriptException("Error en coordenadas");
                var x = Integer.parseInt(arg.substring(0,i));
                var y =  Integer.parseInt(arg.substring(i+1));
                context.sendAndWait("MoveCursor("+(x-1)+","+(y-1)+")");
            return;
            case "exit":
                stop();
            return;
        }
        if (linea.startsWith("&")) {
            parse("KEY "+ linea.substring(1));
        } else {
            context.sendAndWait("String(\"" + linea + "\")");
            context.sendAndWait("Enter()");
        }
    }

    void waitformany(String string) throws ScriptException {
        if (!string.contains(",")) {
            waitfor(string);
            return;
        }
        boolean hidden = false;
        boolean windowpos = false;
        var arguments = string.split(",");
        var len = arguments.length;
        if (arguments[len-1].equals("hidden")) {
            hidden = true;
        } else {
            if (len>2&&arguments[len-2].equals("hidden")) {
                hidden = true;
                windowpos = true;
            }
        }
        if (windowpos)
            len--;
        if (hidden)
            len--;
        if (len == 1) {
            waitfor(arguments[0]);
            return;
        } else
        if (len%2==0) {
            throw new ScriptException("Error");
        }
        while (isRunning) {
            if (context.isAlive()) {
                String screen;
                try {
                    screen = context.readScreen().toUpperCase();
                    for (int i = 0; i < len; i+=2)
                        if (screen.contains(arguments[i].toUpperCase())) {
                            parse("goto " + arguments[i+1]);
                            return;
                        }
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    isRunning = false;
                } catch (NullPointerException e) {
                    JOptionPane.showMessageDialog(context.getMainWindow(),"Error en conexión");
                    isRunning = false;
                }
            } else isRunning = false;
        }

    }
    void waitfor(String textoEsperado) {
        textoEsperado = textoEsperado.trim();
        if (textoEsperado.startsWith("\""))
            textoEsperado = textoEsperado.substring(1,1+textoEsperado.substring(1).indexOf("\""));
        while (isRunning) {
            if (context.isAlive()) {
                try {
                    var screen = context.readScreen().toUpperCase();
                    if (screen.contains(textoEsperado.toUpperCase())) {
                        return;
                    }
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    isRunning = false;
                } catch (NullPointerException e) {
                    JOptionPane.showMessageDialog(context.getMainWindow(),"Error en conexión");
                    isRunning = false;
                }
            } else isRunning = false;
        }
    }

    private static String getParsedString(String arg) {
        arg = arg.trim();
        if (arg.startsWith("'")) {
            var pat = Pattern.compile("'([^']*)'");
            var mat = pat.matcher(arg);
            if (mat.matches())
                arg = mat.group(1);
        } else if (arg.startsWith("\"")) {
            var pat = Pattern.compile("\"([^\"]*)\"");
            var mat = pat.matcher(arg);
            if (mat.matches())
                arg = mat.group(1);
        }
        return arg;
    }

    public static boolean isLabel(String s) {
        if (s.toLowerCase().startsWith("goto"))
            return false;
        return s.endsWith(":");
    }

    private boolean isVariable(String line) {
        if (line.startsWith("$")) {
            while(line.contains(" ")) {
                var iof = line.indexOf(' ');
                var primera = line.substring(0,iof);
                line = primera+line.substring(iof+1);
            }
            while(line.contains("\t")) {
                var iof = line.indexOf('\t');
                var primera = line.substring(0,iof);
                line = primera+line.substring(iof+1);
            }
            var iof = line.indexOf('=');
            if (iof==-1) return false;
            variables.put(line.substring(0,iof),line.substring(iof+1));
            return true;
        }
        return false;
    }

    static String unpack(String line) throws ScriptException {
        var i = line.indexOf('(');
        if (i == -1) return null;
        var j = line.indexOf(')');
        if (j == -1)
            throw new ScriptException("Error en paréntesis");
        return line.substring(i+1,j);
    }

    public void interrupt() {
        stop();
        if (thread!=null)
            thread.interrupt();
    }

}
