package org.codejive.jpm;

/** A program for tests that shows which arguments it got. */
public class PrintArgs {
    public static void main(String... args) {
        for (String arg : args) {
            System.out.println("[" + arg + "]");
        }
    }
}
