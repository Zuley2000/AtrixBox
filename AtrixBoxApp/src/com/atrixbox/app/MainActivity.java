package com.atrixbox.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ViewFlipper;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity {
    private static final String PREFS_NAME = "AtrixBoxPrefs";
    private static final String KEY_WIFI_URL = "wifi_url";
    private static final String USB_URL = "http://127.0.0.1:5000";

    private String wifiUrl = "";
    private String serverUrl = USB_URL;
    private boolean usingUsb = true;
    private volatile boolean discovering = false;

    private ViewFlipper flipper;
    private LinearLayout rootLayout, topBar, navBar;
    private TextView statusPill, clockText, secText, dateText;
    private TextView mediaTitle, mediaArtist, cpuVal, gpuVal, ramVal, netVal;
    private TextView sysCpuBig, sysGpuBig, sysRamBig, sysNetBig;
    private TextView monitorLabel;
    private ImageView screenView;
    private Button streamBtn, pickBtn, fitBtn, audioBtn, ppBtn;
    private boolean streaming = false;
    private boolean fetchingFrame = false;
    private boolean fillScreen = true;
    private boolean audioActive = false;
    private boolean audioThreadRunning = false;
    private String selectedTargetId = "root";
    private String selectedTargetName = "Pantalla completa";

    private View[] dots = new View[4];
    private Handler handler = new Handler();

    private SimpleDateFormat hmFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private SimpleDateFormat sFmt = new SimpleDateFormat("ss", Locale.getDefault());
    private SimpleDateFormat dateFmt = new SimpleDateFormat("EEEE, d 'de' MMMM", new Locale("es", "MX"));

    private float touchStartX = 0f;
    private int currentPage = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        wifiUrl = prefs.getString(KEY_WIFI_URL, "");

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN,
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        );
        hideSystemUI();

        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{Color.parseColor("#0A1314"), Color.parseColor("#060A0B"), Color.parseColor("#0B1E1B")}
        );
        rootLayout.setBackground(bg);
        rootLayout.setPadding(12, 8, 12, 6);

        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        topBar.setPadding(0, 0, 0, 6);

        statusPill = new TextView(this);
        statusPill.setText("Buscando PC...");
        statusPill.setTextSize(11);
        statusPill.setTextColor(Color.parseColor("#FBBF24"));
        statusPill.setPadding(18, 6, 18, 6);
        statusPill.setBackground(makeCard("#2A2210", "#5C481A", 30));
        statusPill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                autoDiscoverServer(true);
            }
        });
        topBar.addView(statusPill);
        rootLayout.addView(topBar);

        flipper = new ViewFlipper(this);
        LinearLayout.LayoutParams flipParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f
        );
        flipper.setLayoutParams(flipParams);
        flipper.addView(buildHomePage());
        flipper.addView(buildShortcutsPage());
        flipper.addView(buildSystemPage());
        flipper.addView(buildMonitorPage());
        rootLayout.addView(flipper);

        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setGravity(Gravity.CENTER);
        navBar.setPadding(0, 8, 0, 2);

        for (int i = 0; i < 4; i++) {
            final int pageIndex = i;
            View dot = new View(this);
            dots[i] = dot;
            dot.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    goToPage(pageIndex);
                }
            });
            navBar.addView(dot);
        }
        updateDots(0);
        rootLayout.addView(navBar);

        setContentView(rootLayout);
        autoDiscoverServer(true);
        startClockAndPolling();
    }

    private String getLocalSubnetPrefix() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wm != null) {
                WifiInfo info = wm.getConnectionInfo();
                if (info != null) {
                    int ip = info.getIpAddress();
                    if (ip != 0) {
                        return (ip & 0xFF) + "." + ((ip >> 8) & 0xFF) + "." + ((ip >> 16) & 0xFF) + ".";
                    }
                }
            }
        } catch (Exception ignored) {}
        return "192.168.1.";
    }

    private void autoDiscoverServer(final boolean showSearching) {
        if (discovering) return;
        discovering = true;
        if (showSearching) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    statusPill.setText("Buscando PC...");
                    statusPill.setTextColor(Color.parseColor("#FBBF24"));
                    statusPill.setBackground(makeCard("#2A2210", "#5C481A", 30));
                }
            });
        }

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // 1. Probar primero USB (127.0.0.1:5000)
                    if (isAlive(USB_URL, 500)) {
                        usingUsb = true;
                        serverUrl = USB_URL;
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() { updateStatusUI(true); }
                        });
                        return;
                    }

                    // 2. Probar la última IP Wi-Fi guardada
                    if (wifiUrl != null && wifiUrl.length() > 0 && isAlive(wifiUrl, 600)) {
                        usingUsb = false;
                        serverUrl = wifiUrl;
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() { updateStatusUI(true); }
                        });
                        return;
                    }

                    // 3. Intentar broadcast UDP puerto 5001
                    try {
                        DatagramSocket ds = new DatagramSocket();
                        ds.setBroadcast(true);
                        ds.setSoTimeout(1000);
                        byte[] sendData = "ATRIXBOX_DISCOVER".getBytes("UTF-8");
                        DatagramPacket sendPacket = new DatagramPacket(
                            sendData, sendData.length,
                            InetAddress.getByName("255.255.255.255"), 5001
                        );
                        ds.send(sendPacket);

                        byte[] recvBuf = new byte[256];
                        DatagramPacket recvPacket = new DatagramPacket(recvBuf, recvBuf.length);
                        ds.receive(recvPacket);
                        String reply = new String(recvPacket.getData(), 0, recvPacket.getLength(), "UTF-8");
                        ds.close();

                        if (reply.contains("ATRIXBOX_HERE")) {
                            String foundIp = recvPacket.getAddress().getHostAddress();
                            saveWifiFound(foundIp);
                            return;
                        }
                    } catch (Exception ignored) {}

                    // 4. Escaneo paralelo de toda la subred Wi-Fi en el puerto 5000
                    String prefix = getLocalSubnetPrefix();
                    final AtomicBoolean found = new AtomicBoolean(false);
                    ExecutorService pool = Executors.newFixedThreadPool(24);
                    for (int i = 1; i <= 254; i++) {
                        final String candidateIp = prefix + i;
                        pool.execute(new Runnable() {
                            @Override
                            public void run() {
                                if (found.get()) return;
                                String url = "http://" + candidateIp + ":5000";
                                if (isAlive(url, 350)) {
                                    if (found.compareAndSet(false, true)) {
                                        saveWifiFound(candidateIp);
                                    }
                                }
                            }
                        });
                    }
                    pool.shutdown();
                    try {
                        pool.awaitTermination(6, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {}

                    if (!found.get()) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() { updateStatusUI(false); }
                        });
                    }
                } finally {
                    discovering = false;
                }
            }
        }).start();
    }

    private void saveWifiFound(final String ip) {
        wifiUrl = "http://" + ip + ":5000";
        usingUsb = false;
        serverUrl = wifiUrl;
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit().putString(KEY_WIFI_URL, wifiUrl).commit();
        runOnUiThread(new Runnable() {
            @Override
            public void run() { updateStatusUI(true); }
        });
    }

    private boolean isAlive(String baseUrl, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(baseUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            return conn.getResponseCode() == 200;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopAudioAndReturnToLaptop();
    }

    private void stopAudioAndReturnToLaptop() {
        audioActive = false;
        if (audioBtn != null) {
            audioBtn.setText("Audio");
        }
        if (monitorLabel != null) {
            monitorLabel.setText(selectedTargetName);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUI();
        }
    }

    private void hideSystemUI() {
        View decorView = getWindow().getDecorView();
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN;
        if (Build.VERSION.SDK_INT >= 19) {
            flags |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        }
        decorView.setSystemUiVisibility(flags);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            touchStartX = ev.getX();
        } else if (ev.getAction() == MotionEvent.ACTION_UP) {
            float diffX = ev.getX() - touchStartX;
            if (Math.abs(diffX) > 110) {
                if (diffX < 0 && currentPage < 3) {
                    goToPage(currentPage + 1);
                    return true;
                } else if (diffX > 0 && currentPage > 0) {
                    goToPage(currentPage - 1);
                    return true;
                }
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private void goToPage(int index) {
        currentPage = index;
        flipper.setDisplayedChild(index);
        updateDots(index);

        if (index == 3) {
            topBar.setVisibility(View.GONE);
            rootLayout.setPadding(0, 0, 0, 0);
            if (!streaming) {
                streaming = true;
                streamBtn.setText("Pausar");
            }
            if (!audioActive) {
                audioActive = true;
                audioBtn.setText("Audio ON");
                startAudioStream();
            }
        } else {
            topBar.setVisibility(View.VISIBLE);
            rootLayout.setPadding(12, 8, 12, 6);
        }
    }

    private View buildHomePage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.45f
        ));

        LinearLayout clockCol = new LinearLayout(this);
        clockCol.setOrientation(LinearLayout.VERTICAL);
        clockCol.setGravity(Gravity.CENTER_VERTICAL);
        clockCol.setPadding(16, 0, 16, 0);
        clockCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f));

        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setGravity(Gravity.TOP);

        clockText = new TextView(this);
        clockText.setText("20:32");
        clockText.setTextSize(54);
        clockText.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clockText.setTextColor(Color.WHITE);
        timeRow.addView(clockText);

        secText = new TextView(this);
        secText.setText("00");
        secText.setTextSize(18);
        secText.setTextColor(Color.parseColor("#9CA3AF"));
        secText.setPadding(6, 12, 0, 0);
        timeRow.addView(secText);
        clockCol.addView(timeRow);

        dateText = new TextView(this);
        dateText.setText("domingo, 20 de diciembre");
        dateText.setTextSize(14);
        dateText.setTextColor(Color.parseColor("#D1D5DB"));
        clockCol.addView(dateText);
        topRow.addView(clockCol);

        LinearLayout mediaCard = new LinearLayout(this);
        mediaCard.setOrientation(LinearLayout.VERTICAL);
        mediaCard.setBackground(makeCard("#111718", "#263235", 22));
        mediaCard.setPadding(20, 14, 20, 14);
        LinearLayout.LayoutParams mediaParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.2f);
        mediaParams.setMargins(8, 0, 0, 8);
        mediaCard.setLayoutParams(mediaParams);

        TextView mediaLabel = new TextView(this);
        mediaLabel.setText("MEDIOS DE COMUNICACIÓN");
        mediaLabel.setTextSize(10);
        mediaLabel.setTypeface(null, Typeface.BOLD);
        mediaLabel.setTextColor(Color.parseColor("#6EE7B7"));
        mediaCard.addView(mediaLabel);

        mediaTitle = new TextView(this);
        mediaTitle.setText("No suena nada");
        mediaTitle.setTextSize(17);
        mediaTitle.setTypeface(null, Typeface.BOLD);
        mediaTitle.setTextColor(Color.WHITE);
        mediaTitle.setSingleLine(true);
        mediaTitle.setPadding(0, 6, 0, 2);
        mediaCard.addView(mediaTitle);

        mediaArtist = new TextView(this);
        mediaArtist.setText("Reproduce algo en tu PC");
        mediaArtist.setTextSize(12);
        mediaArtist.setTextColor(Color.parseColor("#9CA3AF"));
        mediaArtist.setSingleLine(true);
        mediaCard.addView(mediaArtist);

        LinearLayout mediaBtns = new LinearLayout(this);
        mediaBtns.setOrientation(LinearLayout.HORIZONTAL);
        mediaBtns.setGravity(Gravity.CENTER_VERTICAL);
        mediaBtns.setPadding(0, 12, 0, 0);
        mediaBtns.addView(makeMiniBtn("<<", "prev"));
        mediaBtns.addView(makeMiniBtn("PLAY", "playpause"));
        mediaBtns.addView(makeMiniBtn(">>", "next"));
        mediaCard.addView(mediaBtns);

        topRow.addView(mediaCard);
        page.addView(topRow);

        LinearLayout statsRow = new LinearLayout(this);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.85f
        ));

        cpuVal = makeStatCard(statsRow, "CPU", "#34D399");
        gpuVal = makeStatCard(statsRow, "GPU / TEMP", "#A3E635");
        ramVal = makeStatCard(statsRow, "RAM", "#A78BFA");
        netVal = makeStatCard(statsRow, "RED", "#FBBF24");

        page.addView(statsRow);
        return page;
    }

    private View buildShortcutsPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        page.addView(makeShortcutRow(
            new String[]{"Terminal", "Files", "VS Code", "Browser"},
            new String[]{"terminal", "files", "vscode", "browser"},
            new String[]{"#141A1E", "#261E14", "#121D2E", "#122429"}
        ));
        page.addView(makeShortcutRow(
            new String[]{"Spotify", "Calculator", "Settings", "Monitor"},
            new String[]{"spotify", "calc", "settings", "monitor"},
            new String[]{"#0F291A", "#141A1E", "#1A2226", "#102B1F"}
        ));
        page.addView(makeShortcutRow(
            new String[]{"Mute", "Vol -", "Vol +", "Lock"},
            new String[]{"mute", "voldown", "volup", "lock"},
            new String[]{"#291E10", "#171D2E", "#171D2E", "#2E1416"}
        ));
        return page;
    }

    private View buildSystemPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f));
        sysCpuBig = makeStatCard(row1, "PROCESADOR", "#34D399");
        sysGpuBig = makeStatCard(row1, "GRÁFICOS / TEMP", "#A3E635");
        page.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f));
        sysRamBig = makeStatCard(row2, "MEMORIA", "#A78BFA");
        sysNetBig = makeStatCard(row2, "RED", "#FBBF24");
        page.addView(row2);

        return page;
    }

    private View buildMonitorPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(6, 2, 6, 4);

        monitorLabel = new TextView(this);
        monitorLabel.setText(selectedTargetName);
        monitorLabel.setTextSize(11);
        monitorLabel.setTypeface(null, Typeface.BOLD);
        monitorLabel.setTextColor(Color.parseColor("#6EE7B7"));
        monitorLabel.setSingleLine(true);
        monitorLabel.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));
        controls.addView(monitorLabel);

        ppBtn = new Button(this);
        ppBtn.setText("Play/Pausa");
        ppBtn.setTextSize(11);
        ppBtn.setTextColor(Color.WHITE);
        ppBtn.setAllCaps(false);
        ppBtn.setBackground(makeBtnBg("#1F3A3D", "#2E565B", 16));
        LinearLayout.LayoutParams ppParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        ppParams.setMargins(0, 0, 6, 0);
        ppBtn.setLayoutParams(ppParams);
        ppBtn.setPadding(12, 4, 12, 4);
        ppBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendAction("playpause");
            }
        });
        controls.addView(ppBtn);

        audioBtn = new Button(this);
        audioBtn.setText("Audio");
        audioBtn.setTextSize(11);
        audioBtn.setTextColor(Color.WHITE);
        audioBtn.setAllCaps(false);
        audioBtn.setBackground(makeBtnBg("#261B38", "#3D2B59", 16));
        LinearLayout.LayoutParams aParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        aParams.setMargins(0, 0, 6, 0);
        audioBtn.setLayoutParams(aParams);
        audioBtn.setPadding(14, 4, 14, 4);
        audioBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                audioActive = !audioActive;
                audioBtn.setText(audioActive ? "Audio ON" : "Audio");
                if (audioActive) {
                    startAudioStream();
                } else {
                    monitorLabel.setText(selectedTargetName);
                }
            }
        });
        controls.addView(audioBtn);

        fitBtn = new Button(this);
        fitBtn.setText("Llenar");
        fitBtn.setTextSize(11);
        fitBtn.setTextColor(Color.WHITE);
        fitBtn.setAllCaps(false);
        fitBtn.setBackground(makeBtnBg("#1F2A2E", "#2C3D42", 16));
        LinearLayout.LayoutParams fParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        fParams.setMargins(0, 0, 6, 0);
        fitBtn.setLayoutParams(fParams);
        fitBtn.setPadding(14, 4, 14, 4);
        fitBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fillScreen = !fillScreen;
                screenView.setScaleType(fillScreen ? ImageView.ScaleType.FIT_XY : ImageView.ScaleType.FIT_CENTER);
                fitBtn.setText(fillScreen ? "Llenar" : "Ajustar");
            }
        });
        controls.addView(fitBtn);

        pickBtn = new Button(this);
        pickBtn.setText("Elegir");
        pickBtn.setTextSize(11);
        pickBtn.setTextColor(Color.WHITE);
        pickBtn.setAllCaps(false);
        pickBtn.setBackground(makeBtnBg("#17202E", "#283850", 16));
        LinearLayout.LayoutParams pParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        pParams.setMargins(0, 0, 6, 0);
        pickBtn.setLayoutParams(pParams);
        pickBtn.setPadding(16, 4, 16, 4);
        pickBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadAndShowSources();
            }
        });
        controls.addView(pickBtn);

        streamBtn = new Button(this);
        streamBtn.setText("Iniciar");
        streamBtn.setTextSize(11);
        streamBtn.setTextColor(Color.WHITE);
        streamBtn.setAllCaps(false);
        streamBtn.setBackground(makeBtnBg("#112620", "#1F5E4A", 16));
        streamBtn.setPadding(18, 4, 18, 4);
        streamBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                streaming = !streaming;
                streamBtn.setText(streaming ? "Pausar" : "Iniciar");
            }
        });
        controls.addView(streamBtn);
        page.addView(controls);

        screenView = new ImageView(this);
        screenView.setScaleType(ImageView.ScaleType.FIT_XY);
        screenView.setBackgroundColor(Color.BLACK);
        LinearLayout.LayoutParams imgParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f
        );
        screenView.setLayoutParams(imgParams);
        screenView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_UP && streaming) {
                    float rx = event.getX() / Math.max(1, v.getWidth());
                    float ry = event.getY() / Math.max(1, v.getHeight());
                    sendClick(rx, ry);
                }
                return true;
            }
        });
        page.addView(screenView);

        return page;
    }

    private void loadAndShowSources() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    URL url = new URL(serverUrl + "/api/windows");
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(1500);
                    BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    br.close();
                    conn.disconnect();

                    final JSONArray arr = new JSONArray(sb.toString());
                    final String[] names = new String[arr.length()];
                    final String[] ids = new String[arr.length()];
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        names[i] = o.getString("name");
                        ids[i] = o.getString("id");
                    }

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            new AlertDialog.Builder(MainActivity.this)
                                .setTitle("Elige qué ventana ver")
                                .setItems(names, new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialog, int which) {
                                        selectedTargetId = ids[which];
                                        selectedTargetName = names[which];
                                        monitorLabel.setText(selectedTargetName);
                                        if (!streaming) {
                                            streaming = true;
                                            streamBtn.setText("Pausar");
                                        }
                                    }
                                })
                                .show();
                        }
                    });
                } catch (Exception ignored) {}
            }
        }).start();
    }

    private void startAudioStream() {
        if (audioThreadRunning) return;
        audioThreadRunning = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                int sampleRate = 22050;
                int minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                );
                AudioTrack track = new AudioTrack(
                    AudioManager.STREAM_MUSIC,
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minBuf, 4096),
                    AudioTrack.MODE_STREAM
                );
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(serverUrl + "/api/audio");
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(2500);
                    InputStream is = conn.getInputStream();
                    byte[] buffer = new byte[1024];
                    track.play();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            monitorLabel.setText("Audio activo en celular");
                        }
                    });
                    while (audioActive) {
                        int read = is.read(buffer);
                        if (read == -1) break;
                        track.write(buffer, 0, read);
                    }
                    is.close();
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            audioActive = false;
                            audioBtn.setText("Audio");
                            monitorLabel.setText("Error Audio: " + e.getMessage());
                        }
                    });
                } finally {
                    audioThreadRunning = false;
                    try { track.stop(); track.release(); } catch (Exception ignored) {}
                    if (conn != null) conn.disconnect();
                }
            }
        }).start();
    }

    private TextView makeStatCard(LinearLayout parent, String label, String accentColor) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(makeCard("#111718", "#232D30", 20));
        card.setPadding(16, 12, 16, 12);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f);
        params.setMargins(6, 6, 6, 0);
        card.setLayoutParams(params);

        TextView lbl = new TextView(this);
        lbl.setText(label);
        lbl.setTextSize(10);
        lbl.setTypeface(null, Typeface.BOLD);
        lbl.setTextColor(Color.parseColor(accentColor));
        card.addView(lbl);

        TextView val = new TextView(this);
        val.setText("—");
        val.setTextSize(20);
        val.setTypeface(null, Typeface.BOLD);
        val.setTextColor(Color.WHITE);
        val.setPadding(0, 6, 0, 0);
        card.addView(val);

        parent.addView(card);
        return val;
    }

    private Button makeMiniBtn(String text, final String action) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(12);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        b.setBackground(makeBtnBg("#1D272A", "#2C3D42", 40));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, 56, 1.0f);
        p.setMargins(0, 0, 10, 0);
        b.setLayoutParams(p);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { sendAction(action); }
        });
        return b;
    }

    private LinearLayout makeShortcutRow(String[] labels, final String[] actions, String[] colors) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f));
        for (int i = 0; i < labels.length; i++) {
            final String action = actions[i];
            Button btn = new Button(this);
            btn.setText(labels[i]);
            btn.setTextColor(Color.WHITE);
            btn.setTextSize(14);
            btn.setAllCaps(false);
            btn.setBackground(makeBtnBg(colors[i], "#2C3D42", 20));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f);
            p.setMargins(6, 6, 6, 6);
            btn.setLayoutParams(p);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) { sendAction(action); }
            });
            row.addView(btn);
        }
        return row;
    }

    private GradientDrawable makeCard(String fill, String stroke, float radius) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fill));
        gd.setCornerRadius(radius);
        gd.setStroke(2, Color.parseColor(stroke));
        return gd;
    }

    private StateListDrawable makeBtnBg(String fill, String pressed, float radius) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, makeCard(pressed, "#34D399", radius));
        s.addState(new int[]{}, makeCard(fill, "#263235", radius));
        return s;
    }

    private void updateDots(int active) {
        for (int i = 0; i < dots.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(i == active ? 36 : 12, 12);
            p.setMargins(8, 0, 8, 0);
            dots[i].setLayoutParams(p);
            dots[i].setBackground(makeCard(i == active ? "#FFFFFF" : "#374151", i == active ? "#34D399" : "#374151", 10));
        }
    }

    private void updateStatusUI(boolean ok) {
        if (ok) {
            String label = usingUsb ? "USB • Conectado" : ("Wi-Fi • " + serverUrl.replace("http://", "").replace(":5000", ""));
            statusPill.setText(label);
            statusPill.setTextColor(Color.parseColor("#6EE7B7"));
            statusPill.setBackground(makeCard("#112620", "#1F5E4A", 30));
        } else {
            statusPill.setText("Sin PC • Toca para buscar");
            statusPill.setTextColor(Color.parseColor("#FCA5A5"));
            statusPill.setBackground(makeCard("#2A1515", "#5C2626", 30));
        }
    }

    private void startClockAndPolling() {
        handler.post(new Runnable() {
            int tick = 0;
            @Override
            public void run() {
                Date now = new Date();
                clockText.setText(hmFmt.format(now));
                secText.setText(sFmt.format(now));
                dateText.setText(dateFmt.format(now));
                if (tick % 3 == 0) {
                    pollStats();
                }
                if (streaming && currentPage == 3 && !fetchingFrame) {
                    fetchScreenFrame();
                }
                tick++;
                handler.postDelayed(this, 900);
            }
        });
    }

    private void fetchScreenFrame() {
        fetchingFrame = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String enc = URLEncoder.encode(selectedTargetId, "UTF-8");
                    URL url = new URL(serverUrl + "/api/screen?target=" + enc + "&t=" + System.currentTimeMillis());
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(1500);
                    conn.setReadTimeout(2500);
                    InputStream is = conn.getInputStream();
                    final Bitmap bmp = BitmapFactory.decodeStream(is);
                    is.close();
                    conn.disconnect();
                    if (bmp != null) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                screenView.setImageBitmap(bmp);
                            }
                        });
                    }
                } catch (Exception ignored) {
                } finally {
                    fetchingFrame = false;
                }
            }
        }).start();
    }

    private void pollStats() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    URL url = new URL(serverUrl + "/api/stats");
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(1500);
                    conn.setReadTimeout(1500);
                    BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    br.close();
                    conn.disconnect();

                    final JSONObject json = new JSONObject(sb.toString());
                    final int cpu = json.getInt("cpu");
                    final int ram = json.getInt("ram");
                    final String gpu = json.optString("gpu", "OK");
                    final String net = json.optString("net", "OK");
                    final JSONObject media = json.getJSONObject("media");
                    final String mTitle = media.getString("title");
                    final String mArtist = media.getString("artist");

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            updateStatusUI(true);
                            cpuVal.setText(cpu + "%");
                            gpuVal.setText(gpu);
                            ramVal.setText(ram + "%");
                            netVal.setText(net);
                            sysCpuBig.setText(cpu + "%");
                            sysGpuBig.setText(gpu);
                            sysRamBig.setText(ram + "%");
                            sysNetBig.setText(net);
                            mediaTitle.setText(mTitle);
                            mediaArtist.setText(mArtist);
                        }
                    });
                } catch (Exception e) {
                    autoDiscoverServer(false);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            updateStatusUI(false);
                        }
                    });
                }
            }
        }).start();
    }

    private void sendAction(final String action) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    URL url = new URL(serverUrl + "/api/" + action);
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(1500);
                    conn.getResponseCode();
                    conn.disconnect();
                } catch (Exception ignored) {}
            }
        }).start();
    }

    private void sendClick(final float rx, final float ry) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    URL url = new URL(serverUrl + "/api/click?x=" + rx + "&y=" + ry);
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(1000);
                    conn.getResponseCode();
                    conn.disconnect();
                } catch (Exception ignored) {}
            }
        }).start();
    }
}