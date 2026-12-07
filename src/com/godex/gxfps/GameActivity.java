package com.godex.gxfps;

import android.app.Activity;
import android.media.AudioManager;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * Main Fullscreen Host Activity for GX Dead Zone v5.0 - Battlegrounds 3D (Free Fire Edition).
 * Layers the native-resolution 2D Pro HUD directly above the True-3D OpenGL ES 2.0 GLSurfaceView.
 */
public class GameActivity extends Activity {

    private static final int IMMERSIVE_STICKY = 0x00001000; // View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

    private SoundEngine sound;
    private GameState gameState;
    private GameView glView;
    private HudView hudView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashGuard.install(getApplicationContext());
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams wlp = getWindow().getAttributes();
            wlp.layoutInDisplayCutoutMode = android.os.Build.VERSION.SDK_INT >= 30
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(wlp);
        }
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        sound = new SoundEngine(this);
        gameState = new GameState(this, sound);
        android.content.Intent qi = getIntent();
        if (qi != null && qi.hasExtra("qa_x")) {
            GameState.qaX = qi.getFloatExtra("qa_x", -1f);
            GameState.qaZ = qi.getFloatExtra("qa_z", -1f);
            GameState.qaRak = qi.getBooleanExtra("qa_rak", false);
            GameState.qaYaw = qi.getFloatExtra("qa_yaw", 0f);
            GameState.qaVeh = qi.getIntExtra("qa_veh", -1);
            GameState.qaChute = qi.getBooleanExtra("qa_chute", false);
            GameState.qaGems = qi.getBooleanExtra("qa_gems", false);
        }
        if (qi != null) GameState.qaSpeed = Math.max(1, Math.min(8, qi.getIntExtra("qa_speed", 1)));
        hudView = new HudView(this, gameState);
        glView = new GameView(this, gameState, hudView);

        FrameLayout root = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(glView, lp);
        root.addView(hudView, lp);
        setContentView(root);
        hideBars();
    }

    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideBars();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (glView != null) glView.onResume();
        if (hudView != null) hudView.invalidate();
        if (sound != null) sound.onResume();
    }

    @Override
    protected void onDestroy() {
        if (gameState != null) gameState.lan.close();
        if (sound != null) sound.shutdown();
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        if (sound != null) sound.onPause();
        if (gameState != null) {
            synchronized (gameState) {
                gameState.moveJoyX = 0f;
                gameState.moveJoyY = 0f;
                gameState.fireHeld = false;
                if (gameState.screen == GameState.SCREEN_PLAYING) {
                    gameState.screen = GameState.SCREEN_PAUSED;
                }
            }
        }
        if (glView != null) glView.onPause();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (gameState != null) {
            synchronized (gameState) {
                if (gameState.screen == GameState.SCREEN_SETTINGS || gameState.screen == GameState.SCREEN_LAN) {
                    if (gameState.screen == GameState.SCREEN_LAN) gameState.lan.close();
                    gameState.saveSettings();
                    gameState.screen = GameState.SCREEN_LOBBY;
                    if (hudView != null) hudView.invalidate();
                    return;
                }
                if (gameState.screen == GameState.SCREEN_LOADING || gameState.screen == GameState.SCREEN_SPLASH) return;
                if (gameState.screen == GameState.SCREEN_HOWTO) {
                    gameState.screen = GameState.SCREEN_LOBBY;
                    if (hudView != null) hudView.invalidate();
                    return;
                }
                if (gameState.screen == GameState.SCREEN_PLAYING) {
                    gameState.screen = GameState.SCREEN_PAUSED;
                    if (hudView != null) hudView.invalidate();
                    return;
                }
                if (gameState.screen == GameState.SCREEN_PAUSED
                        || gameState.screen == GameState.SCREEN_GAMEOVER
                        || gameState.screen == GameState.SCREEN_VICTORY) {
                    gameState.goToLobby();
                    if (hudView != null) hudView.invalidate();
                    return;
                }
            }
        }
        super.onBackPressed();
    }
}
