package org.openthedoor.lab;

import java.awt.*;
import java.net.*;
import java.util.concurrent.TimeUnit;
import javax.swing.*;

/** Standalone lab receiver. Never privileged, never started by OpenTheDoor. */
public final class LabWindow {
    private static final JLabel status=new JLabel("En attente des deux applications de test");
    private static final JLabel game=new JLabel("LAB_GAME    0");
    private static final JLabel other=new JLabel("LAB_OTHER    0");

    public static void main(String[] args) {
        SwingUtilities.invokeLater(()->{
            var window=new JFrame("OpenTheDoor · Laboratoire Nox");
            var box=new JPanel(new GridLayout(0,1,0,10));
            box.setBorder(BorderFactory.createEmptyBorder(22,24,22,24));
            window.setContentPane(box);
            window.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            box.add(status);
            for(var label:new JLabel[]{game,other}){
                label.setFont(new Font(Font.MONOSPACED,Font.BOLD,22));
                box.add(label);
            }
            box.add(new JLabel("Ce PC uniquement   ·   5 minutes ou 16 messages"));
            var close=new JButton("Fermer le laboratoire");
            close.addActionListener(event->System.exit(0));
            box.add(close);
            window.pack();
            window.setSize(Math.max(530,window.getWidth()),window.getHeight());
            window.setLocationByPlatform(true);
            window.setVisible(true);
            Thread.startVirtualThread(LabWindow::listen);
        });
    }

    private static void listen() {
        try(var server=new ServerSocket(Exchange.PORT,4,InetAddress.getByName("127.0.0.1"))){
            server.setSoTimeout(1000);
            long end=System.nanoTime()+TimeUnit.MINUTES.toNanos(5);
            int a=0,b=0;
            while(a+b<16 && System.nanoTime()<end){
                try{
                    String marker=LabHost.receive(server);
                    if(marker.equals("LAB_GAME"))a++;else b++;
                    int first=a,second=b;
                    SwingUtilities.invokeLater(()->{
                        status.setText("Dernier message reçu    "+marker);
                        game.setText("LAB_GAME    "+first);
                        other.setText("LAB_OTHER   "+second);
                    });
                }catch(SocketTimeoutException ignored){ }
                catch(java.io.IOException rejected){
                    SwingUtilities.invokeLater(()->status.setText("Message inconnu ou incomplet, ignoré."));
                }
            }
            SwingUtilities.invokeLater(()->status.setText("Test terminé. Rouvrez le laboratoire pour recommencer."));
        }catch(java.io.IOException busy){
            SwingUtilities.invokeLater(()->status.setText("Liaison indisponible. Fermez l’autre laboratoire puis réessayez."));
        }
    }
}
