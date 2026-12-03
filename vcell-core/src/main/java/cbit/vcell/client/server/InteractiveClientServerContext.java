package cbit.vcell.client.server;

public interface InteractiveClientServerContext {
    void showErrorDialog(String errorMessage);

    void showWarningDialog(String warningMessage);

    void clearConnectWarning();

    void showConnectWarning(String message);

    /**
     * A blocking dialog telling the user to update VCell, with {@code downloadUrl} shown so it can be selected and
     * copied (migration plan D-16, decision C). Returns when the user closes it.
     */
    default void showMustUpdateDialog(String message, String downloadUrl) {
        showErrorDialog(message + "\n\n" + downloadUrl);
    }
}
