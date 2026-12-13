package io.rollingstart.server;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;

// Starts the game: the local server, then the player's browser on its page.
// Closing this terminal or pressing Quit in the game stops it.
//   --no-browser   don't open a browser (the address is printed instead)
public final class Main {
    private Main(){}

    public static void main(String[] args) throws IOException {
        boolean openBrowser = true;
        for(String arg : args)
            if(arg.equals("--no-browser"))
                openBrowser = false;
        SaveManager saves = new SaveManager(SaveManager.defaultFolder());
        int adopted = saves.adoptLegacySaves(SaveManager.legacyFolder());
        if(adopted > 0)
            System.out.println("Copied " + adopted + " save(s) from " + SaveManager.legacyFolder() + " (the originals are still there).");
        Game game = new Game(saves);
        // 1.3.1: autosaves are written in the background, so closing (Quit, Ctrl+C, closing the
        // terminal) first waits for the last one
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try{
                saves.flush();
            }
            catch(IOException e){
                System.out.println("Warning: " + e.getMessage());
            }
        }, "save-on-exit"));
        GameServer server = new GameServer(game, 0, () -> {
            System.out.println("Game closed. Goodbye!");
            System.exit(0);
        });
        server.start();
        URI address = server.address();
        System.out.println("Rolling Start is running at " + address);
        System.out.println("Keep this window open while you play; close it or press Quit in the game to stop.");
        if(openBrowser && !browse(address))
            System.out.println("Couldn't open a browser; paste the address above into one.");
    }

    private static boolean browse(URI address){
        try{
            if(Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)){
                Desktop.getDesktop().browse(address);
                return true;
            }
            String os = System.getProperty("os.name").toLowerCase();
            String[] command = os.contains("mac") ? new String[]{"open", address.toString()}
                : os.contains("win") ? new String[]{"rundll32", "url.dll,FileProtocolHandler", address.toString()}
                : new String[]{"xdg-open", address.toString()};
            new ProcessBuilder(command).start();
            return true;
        }
        catch(IOException | UnsupportedOperationException e){
            return false;
        }
    }
}
