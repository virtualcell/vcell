package cbit.vcell.desktop;

import cbit.vcell.client.TopLevelWindowManager;
import cbit.vcell.client.VCellClient;
import cbit.vcell.client.server.ClientServerInfo;
import cbit.vcell.client.task.AsynchClientTask;
import org.vcell.api.utils.Auth0ConnectionUtils;
import com.google.inject.Inject;
import com.google.inject.name.Named;
import org.vcell.DependencyConstants;
import org.vcell.util.gui.VCellIcons;

import javax.swing.*;
import java.util.Hashtable;

public class ClientLogin {

    /**
     * The task hashtable's key: true to connect without signing in (docs/api-v2-anonymous-access-design.md §4.2), with
     * no token and no user; false to sign in through the browser.
     */
    public static final String NOT_SIGNED_IN = "notSignedIn";

    public enum LoginOptions {
        FULL_DIALOG,
        STANDARD_LOGIN,
        GUEST_LOGIN
    }


    public static String showFullLoginPanel(){
        String SKIP = "Skip", GUEST = "Guest", LOGIN = "Login";
        String[] options = new String[] {SKIP, GUEST, LOGIN};
        int result = JOptionPane.showOptionDialog(null,
                """
                        Welcome to The Virtual Cell!
                        
                        For non-guest logins, VCell now uses `Auth0`,
                        a browser based way to securely login to VCell.

                        (Note: If you do not log out, `Auth0` will
                        automatically log you in when you reopen VCell)
                        
                        Please select one of the following login options.""","Login to VCell",
                JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.INFORMATION_MESSAGE, VCellIcons.makeIcon("/icons/vcell.png"), options, "Login");
        return result < 0 ? SKIP : options[result];
    }

    public static String showAcceptLoginPanel(){
        String OKAY = "Okay", CANCEL = "Cancel";
        String[] options = new String[] {OKAY, CANCEL};
        int result = JOptionPane.showOptionDialog(null, "VCell is going to redirect you to your browser to login. Do you wish to proceed?",
                "VCell Login", JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE, null, options, "Okay");
        return result < 0 ? CANCEL : options[result];
    }

    public static boolean doesTheUserWantToLogin(String answer){
        return switch (answer) {
            case "Guest", "Login", "Okay" -> true;
            default -> false;
        };
    }

    public static boolean doesTheUserWantToBeGuest(String answer){
        return switch (answer) {
            case "Guest" -> true;
            default -> false;
        };
    }

    public static AsynchClientTask popupLogin(){
        return popupLogin(LoginOptions.FULL_DIALOG);
    }

    public static AsynchClientTask popupLogin(LoginOptions loginOption){
        AsynchClientTask task = new AsynchClientTask("Popup Login...", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
            @Override
            public void run(Hashtable<String, Object> hashTable) throws Exception {
                boolean showPopupMenu = Auth0ConnectionUtils.shouldWeShowLoginPopUp();
                hashTable.put("login", true);
                hashTable.put(NOT_SIGNED_IN, false);
                if (!showPopupMenu) return;
                String result = LoginOptions.FULL_DIALOG.equals(loginOption) ?
                        ClientLogin.showFullLoginPanel() : LoginOptions.STANDARD_LOGIN.equals(loginOption) ?
                        "Login" : LoginOptions.GUEST_LOGIN.equals(loginOption) ?
                        "Guest" : "Skip";
                hashTable.put("login", ClientLogin.doesTheUserWantToLogin(result));
                hashTable.put(NOT_SIGNED_IN, ClientLogin.doesTheUserWantToBeGuest(result));
            }
        };
        return task;
    }



    /** Logs in again, without asking, if the user did not log out last time; otherwise leaves them logged out. */
    public static AsynchClientTask loginIfStillLoggedIn(){
        return new AsynchClientTask("Checking Login...", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
            @Override
            public void run(Hashtable<String, Object> hashTable) throws Exception {
                hashTable.put("login", !Auth0ConnectionUtils.shouldWeShowLoginPopUp());
                hashTable.put(NOT_SIGNED_IN, false);
            }
        };
    }

    public static AsynchClientTask loginWithAuth0(Auth0ConnectionUtils auth0ConnectionUtils){
        AsynchClientTask task = new AsynchClientTask("Login With Auth0...", AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {
            @Override
            public void run(Hashtable<String, Object> hashTable) throws Exception {
                if ((boolean)hashTable.get("login")) {
                    boolean notSignedIn = (boolean)hashTable.get(NOT_SIGNED_IN);
                    // a sign-up (from a session not signed in, say) opens the browser on the sign-up screen, then logs in
                    auth0ConnectionUtils.auth0SignIn(notSignedIn, Boolean.TRUE.equals(hashTable.get("signUp")));
                }
            }
        };
        return task;
    }

    @Inject @Named(DependencyConstants.VCELL_QUARKUS_API_HOST)
    static String hostname;

    @Inject
    public static AsynchClientTask connectToServer(Auth0ConnectionUtils auth0ConnectionUtils,
                                                   ClientServerInfo clientServerInfo){

        AsynchClientTask task  = new AsynchClientTask("Connecting to Server", AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {
            public void run(Hashtable<String, Object> hashTable) throws Exception {


//                String hostname = VCellClientMain.injector.getInstance(Key.get(String.class, Names.named(DependencyConstants.VCELL_QUARKUS_API_HOST)));
                // try server connection
                boolean login = (boolean)hashTable.get("login");
                boolean notSignedIn = (boolean)hashTable.get(NOT_SIGNED_IN);
                if (login) {
                    if (!notSignedIn){
                        int numberOfPolls = 0;
                        while(!auth0ConnectionUtils.isVCellIdentityMapped()){
                            if (numberOfPolls==100) {
                                String message = "Please restart the VCell application for we can't find your UserID. " +
                                        "If you have not created/claimed " +
                                        "a UserID on the website https://" + hostname + "/profile, please do so.";
                                JOptionPane.showMessageDialog(null, message,
                                        "Restart the Application", JOptionPane.ERROR_MESSAGE, null);
                                return;
                            }
                            numberOfPolls++;
                            Thread.sleep(5000); // Poll every 5 seconds
                        }
                        Auth0ConnectionUtils.setShowLoginPopUp(false);
                    }
                    TopLevelWindowManager currWindowManager = (TopLevelWindowManager)hashTable.get("currWindowManager");
                    // not signed in: no user name, so the connection asks for no token and has no user (§4.2)
                    ClientServerInfo newClientServerInfo = notSignedIn ?
                            VCellClient.createClientServerInfo(clientServerInfo, null)
                            : VCellClient.createClientServerInfo(clientServerInfo, auth0ConnectionUtils.getAuth0MappedUser());
                    VCellClient.getInstance().getRequestManager().connectToServer(currWindowManager, newClientServerInfo);
                }
            }
        };
        return task;
    }

}

















