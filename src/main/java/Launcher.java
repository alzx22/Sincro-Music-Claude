/**
 * Clase de arranque. No extiende Application a propósito: así Java no exige
 * los módulos de JavaFX al iniciar y funciona desde NetBeans / classpath.
 */
public class Launcher {
    public static void main(String[] args) {
        System.setProperty("java.awt.headless", "false"); // necesario para el icono de bandeja
        MusicPlayer.main(args);
    }
}
