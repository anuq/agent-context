package test;

public class App {
    private final Greeter greeter = new GreeterImpl();

    public String run() {
        return greeter.greet("Ada");
    }
}
