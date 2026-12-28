package io.github.gtamayoc.devtoolbox.adb;

/** Programa mínimo, sin dependencias, que escribe cada argumento recibido en una línea. */
public final class EchoArguments {

    private EchoArguments() {
    }

    public static void main(String[] args) {
        for (String arg : args) {
            System.out.println(arg);
        }
    }
}
