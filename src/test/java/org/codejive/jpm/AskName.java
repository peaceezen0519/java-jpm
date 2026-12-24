package org.codejive.jpm;

import java.util.Scanner;

/** A program for tests that asks for a name and greets it. */
public class AskName {
    public static void main(String... args) {
        System.out.print("Name? ");
        System.out.flush();
        Scanner in = new Scanner(System.in);
        System.out.println(in.hasNextLine() ? "Hello " + in.nextLine() : "no input");
    }
}
