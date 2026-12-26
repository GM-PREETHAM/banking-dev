package in.aroha.bank;

/** A banking rule was broken. The transaction rolls back and the message is shown to the user. */
class Invalid extends RuntimeException {
    Invalid(String message) {
        super(message);
    }

    static void check(boolean ok, String message) {
        if (!ok) throw new Invalid(message);
    }
}
