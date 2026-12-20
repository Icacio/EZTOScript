package CDAGetter;

import pluginapi.*;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.util.LinkedList;
import java.util.List;
import java.util.regex.Pattern;

public class ExportCDA implements PluginModule {
    private boolean isRunning = false;

    private Window thisWindow;
    private Thread thread;

    private static Button selected;
    private static MyTextField textSelected;
    private static String fileOut;
    private static Context outercontext;
    private static Context innercontext;

    @Override
    public String getName() {
        return "Reporte a archivos";
    }


    @Override
    public void run(Context context) {
        outercontext = context;
        innercontext = new MyContext(context) {

            @Override
            public void finish() {
            }

            @Override
            public void setStatus(String s) {
            }
        };
        var frame = outercontext.getMainWindow();
        thisWindow = new Dialog(frame);
        thisWindow.add(new Panel(),BorderLayout.NORTH);
        var mainPan = new Panel(new BorderLayout());
        var southPan = new Panel(new BorderLayout());
        thisWindow.add(mainPan);
        mainPan.add(southPan,BorderLayout.SOUTH);
        mainPan = (Panel) mainPan.add(new Panel());
        var card = new Panel(new BorderLayout());
        mainPan.add(card);
        var con = new Panel();
        var nor = new Panel();
        card.add(nor,BorderLayout.NORTH);
        card.add(con);
        var grup = new CheckboxGroup();
        var opB = new Checkbox("Script para actualizar",false,grup);
        nor.add(opB);
        var opC = new Checkbox("Actualiza con Enter ",true,grup);
        var scriptR = new TextArea(15,25);
        con.add(scriptR);
        var but = new Button("Browse");
        opB.addItemListener((e) ->{
            scriptR.setEditable(true);
            scriptR.setEnabled(true);
            but.setEnabled(true);
        });
        opC.addItemListener((e)->{
            scriptR.setEditable(false);
            scriptR.setEnabled(false);
            but.setEnabled(false);
        });
        opB.setEnabled(true);
        nor.add(but);
        nor.add(opC);
        var das = new TextField();
        String[] previoustext = {"00:00"};
        das.setText(previoustext[0]);
        var textList = new LinkedList<MyTextField>();
        das.addTextListener((ignored)->{
            var a = das.getCaretPosition();
            var getText = das.getText();
            if (getText.isEmpty()) {
                das.setText(":");
            } else {
                if (getText.matches("[0-9]*:[0-9]*")) {
                    previoustext[0] = getText;
                } else {
                   das.setText(previoustext[0]);
                   das.setCaretPosition(a);
                }
            }
        });
        nor.add(das);
        but.addActionListener((ignored)->{
            var dialog = new FileDialog(frame,"Select script file name");
            dialog.setFile("*.txt");
            dialog.setVisible(true);
            var name = dialog.getFile();
            if (name == null)
                return;
            var path = dialog.getDirectory()+name;
            File file = new File(path);
            if (!file.exists())
                return;

            try (var br = new BufferedReader(new FileReader(path))) {
                var sb = new StringBuilder();
                String line;
                while ((line = br.readLine())!=null) {
                    sb.append(line).append("\n");
                }
                scriptR.setText(sb.toString());
            } catch (IOException e) {
                JOptionPane.showMessageDialog(frame,"Error al leer script:\n");
            }
        });
        var start = new Button("Inicia");
        southPan.add(new Panel(),BorderLayout.SOUTH);
        southPan = (Panel) southPan.add(new Panel());
        var pp = new Panel(new GridLayout(0,1));
        southPan.add(pp);
        ((Button)southPan.add(new Button("Captura"))).addActionListener((ignored3)->{
            thisWindow.setVisible(false);
            outercontext.setStatus("Esperando ubicación");
            thread = new Thread(()->{//captura
                var getCursor = "query(cursor)";
                var oldposition = outercontext.sendAndWait(getCursor);
                String position;
                while ((position = outercontext.sendAndWait(getCursor)).equals(oldposition)) {
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                        thisWindow.dispose();
                    }
                }
                position = position.trim();
                var mat = Pattern.compile("(\\d+)\\s+(\\d+)").matcher(position);
                if (mat.matches()) {
                    var x = Integer.parseInt(mat.group(1));
                    var y = Integer.parseInt(mat.group(2));
                    textSelected.setText((x+1)+","+(y+1)+",1");
                }
                else System.out.println("error");
                thisWindow.setVisible(true);
                outercontext.setStatus("Esperando ventana.");
            });
            thread.start();
        });
        ((Button)southPan.add(new Button("hora"))).addActionListener((e)->{
            textSelected.setText("2,73,8");
        });
        southPan.add(start);
        var botones = new Panel();
        var cardManager = new CardLayout();
        Panel textos = new Panel(cardManager);
        pp.add(botones);
        var buttonList = new LinkedList<Button>();
        pp.add(textos);
        var mas = new Button("+");
        var menos = new Button("-");
        var firstButton = new Button("1");
        selected = firstButton;
        var firstText = new MyTextField();
        textSelected = firstText;
        textList.add(firstText);
        botones.add(mas);
        ActionListener action = (e)->
            enableCard(cardManager,textos,(Button)e.getSource(),textList);
        firstButton.addActionListener(action);
        mas.addActionListener((ignored)->{
            var size = buttonList.size();
            if (size<2) {
                menos.setVisible(true);
                menos.setEnabled(true);
            } else
            if (size>13) {
                mas.setVisible(false);
                mas.setEnabled(false);
            }
            if (size>14) {
                return;
            }
            var b = new Button(String.valueOf(size+2));
            b.addActionListener(action);
            textList.add(new MyTextField());
            buttonList.add(b);

            botones.removeAll();
            textos.removeAll();


            botones.add(menos);
            botones.add(firstButton);

            textos.add(firstText,"1");
            System.out.println(firstText.getText());
            System.out.println("for");
            for(int i = 0; i < buttonList.size();i++) {
                var val = String.valueOf(i+2);
                botones.add(buttonList.get(i));
                textos.add(textList.get(i+1),val);
                System.out.println(val);
            }
            System.out.println("endFor");
            botones.add(mas);
            System.out.println("mas");
            System.out.println(b.getLabel());
            enableCard(cardManager,textos,b,textList);
            thisWindow.revalidate();
        });
        menos.addActionListener((ignored0)->{
            if (textList.size()<3){
                menos.setEnabled(false);
                menos.setVisible(false);
                firstText.setVisible(false);
            }
            if (textList.isEmpty())
                return;
            if (textList.size()>14) {
                mas.setVisible(true);
                mas.setEnabled(true);
            }

            var t = textList.get(textList.size() - 1);
            var b = buttonList.get(buttonList.size() - 1);
            textos.remove(t);
            botones.remove(b);
            if (b==selected) {
                var n = (buttonList.size()>2)?buttonList.get(buttonList.size() - 1):firstButton;

                System.out.println("menos");
                System.out.println(n.getLabel());
                enableCard(cardManager, textos,n, textList);
            }
            textList.remove(t);
            buttonList.remove(b);

            thisWindow.revalidate();
        });
        textos.add(firstText,"1");
        start.addActionListener((ignored)->{
            var opc = opC.getState();
            var getText = das.getText();
            if (!getText.matches("[0-9][0-9]:[0-9][0-9]")) {
                JOptionPane.showMessageDialog(null,"Error en intervalo");
                das.requestFocusInWindow();
                return;
            }
            var fd = new FileDialog(outercontext.getMainWindow());
            fd.setVisible(true);
            var name = fd.getFile();
            if (name == null) {
                System.out.println("name is null");
                return;
            }
            else {
                fileOut = fd.getDirectory() + name;
            }
            var linesR = scriptR.getText().toUpperCase().split("\n");
            int min = Integer.parseInt(getText.substring(0, 2));
            int sec = Integer.parseInt(getText.substring(3));
            var millis = (min * 60 + sec) * 1000;
            thisWindow.dispose();
            thread = new Thread(()-> {//start
                isRunning = true;
                thisWindow = null;
                outercontext.setStatus("Esperando intervalo de " + millis / 1000);
                try {
                    var r = outercontext.buildScript(opc ?
                            new String[]{"key Enter"} :
                            linesR, innercontext, null);
                    try {
                        while (isRunning) {
                            outercontext.setStatus("Esperando intervalo");
                            Thread.sleep(millis);
                            outercontext.setStatus("Imprimiendo archivo");
                            r.run(innercontext);
                            imprimir(textList, outercontext.readScreen());
                        }
                    } catch (InterruptedException | IOException e) {
                        isRunning = false;
                    }
                } catch (ScriptException e) {
                    throw new RuntimeException(e);
                }
            });

            thread.start();
        });

        thisWindow.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                thisWindow.dispose();
                outercontext.finish();
            }
        });
        thisWindow.pack();
        thisWindow.setVisible(true);

    }

    private void imprimir(List<MyTextField> textList, String s) throws IOException {
        var lines = s.split("\n");
        var p = Pattern.compile("(\\d+),(\\d+),(\\d+)");
        try (var bw = new BufferedWriter(new FileWriter(fileOut,true))) {
            System.out.println(textList.size());
            for(var text:textList) {
                var thisText = text.getText();
                var m = p.matcher(thisText);
                if (m.matches()) {
                    var y = Integer.parseInt(m.group(1))-1;
                    var x = Integer.parseInt(m.group(2))-1;
                    var z = Integer.parseInt(m.group(3));
                    if (lines[y].length()>x+z)
                        bw.write(lines[y].substring(x,x+z));
                    else
                        bw.write(lines[y].substring(x));
                    bw.write(";");
                }
            }
            bw.write('\n');
        } catch (IOException e) {
            throw e;
        }
    }

    private static void enableCard(CardLayout cardManager, Panel textos, Button b, List<MyTextField> textList) {
        selected.setEnabled(true);
        selected = b;
        var num = b.getLabel();
        b.setEnabled(false);
        cardManager.show(textos,num);
        var x = Integer.parseInt(num)-1;
        textSelected = textList.get(x);
    }

    @Override
    public void interrupt() {
        if (thisWindow!=null)
            thisWindow.dispose();
        if (isRunning) {
            isRunning = false;
            thread.interrupt();
        }
    }

}
