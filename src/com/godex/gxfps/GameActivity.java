package com.godex.gxfps;

import android.app.Activity;
import android.media.AudioManager;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * Main fullscreen host activity for GX Dead Zone v3.0 (True 3D OpenGL ES 2.0).
 * Layers the native-resolution 2D HudView directly above the 3D GLSurfaceView.
 */
public class GameActivity extends Activity {

    private static final int IMMERSIVE_STICKY = 0x00001000; // View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

    private GameState gameState;
    private GameView glView;
    private HudView hudView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        gameState = new GameState(this);
        glView = new GameView(this, gameState);
        hudView = new HudView(this, gameState);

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
        if (gameState != null) gameState.startSound();
        if (glView != null) glView.onResume();
        if (hudView != null) hudView.invalidate();
    }

    @Override
    protected void onPause() {
        if (gameState != null) {
            gameState.clearInput();
            gameState.stopSound();
        }
        if (glView != null) glView.onPause();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (gameState != null) {
            if (gameState.state == GameState.MENU && gameState.showHelp) {
                gameState.showHelp = false;
                if (hudView != null) hudView.invalidate();
                return;
            }
            if (gameState.state != GameState.MENU) {
                gameState.returnToLobby();
                if (hudView != null) hudView.invalidate();
                return;
            }
        }
        super.onBackPressed();
    }
}
