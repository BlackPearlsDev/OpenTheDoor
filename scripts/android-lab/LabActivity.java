package org.openthedoor.lab;

import android.app.Activity;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.util.Locale;

/** Lab-only fixture. No network request on launch, no configurable address or payload. */
public final class LabActivity extends Activity {
    private final boolean french = "fr".equals(Locale.getDefault().getLanguage());
    private Button send;
    private TextView status;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);
        page.setPadding(24, 24, 24, 24);
        TextView title = new TextView(this);
        title.setTextSize(24);
        title.setText(Target.MARKER);
        page.addView(title);
        TextView intro = new TextView(this);
        intro.setGravity(Gravity.CENTER);
        intro.setText((french ? "Test réservé à l’émulateur local" : "Local emulator test only")
                + "\n" + Target.ENDPOINT + "\n\n"
                + (french ? "Vérifiez que le serveur de test est ouvert sur votre PC."
                          : "Check that the test server is running on your PC."));
        page.addView(intro);
        send = new Button(this);
        send.setText(french ? "Envoyer un message de test" : "Send one test message");
        send.setOnClickListener(view -> {
            send.setEnabled(false);
            status.setText(french ? "Vérification…" : "Checking…");
            new Thread(this::test).start();
        });
        page.addView(send);
        status = new TextView(this);
        status.setGravity(Gravity.CENTER);
        page.addView(status);
        setContentView(page);
    }

    // Check the expected NAT route without binding the socket to a specific network.
    // Binding would risk sending the test message outside the application VPN.
    @SuppressWarnings("deprecation")
    private boolean hasLabGateway() {
        ConnectivityManager manager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        for (Network network : manager.getAllNetworks()) {
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) continue;
            LinkProperties properties = manager.getLinkProperties(network);
            if (properties == null) continue;
            for (RouteInfo route : properties.getRoutes()) {
                if (route.isDefaultRoute() && route.getGateway() != null
                        && Target.GATEWAY.equals(route.getGateway().getHostAddress())) return true;
            }
        }
        return false;
    }

    private void test() {
        String outcome;
        try {
            if (!hasLabGateway()) {
                outcome = french ? "Passerelle de test absente. Aucun envoi."
                                 : "Test gateway unavailable. Nothing sent.";
            } else {
                Exchange.probe(Target.GATEWAY, Exchange.PORT, Target.MARKER);
                outcome = french ? "Le serveur a confirmé la réception." : "Server confirmed receipt.";
            }
        } catch (IOException | SecurityException failure) {
            outcome = french ? "Aucune confirmation. Vérifiez le serveur de test et l’émulateur."
                             : "No confirmation. Check the test server and emulator.";
        }
        String message = outcome;
        runOnUiThread(() -> {
            if (!isDestroyed()) {
                status.setText(message);
                send.setEnabled(true);
            }
        });
    }
}
