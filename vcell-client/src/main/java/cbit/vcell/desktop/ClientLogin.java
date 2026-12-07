package cbit.vcell.desktop;

import cbit.vcell.client.WelcomeWindowManager;
import cbit.vcell.client.TopLevelWindowManager;
import cbit.vcell.client.VCellClient;
import cbit.vcell.client.server.ClientServerInfo;
import cbit.vcell.client.task.AsynchClientTask;
import org.vcell.api.utils.Auth0ConnectionUtils;
import com.google.inject.Inject;
import com.google.inject.name.Named;
import org.vcell.DependencyConstants;
import org.vcell.util.UserCancelException;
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
        STANDARD_LOGIN
    }

    /** The two choices (anonymous-access design §4.4, AA-1): the first is the default. */
    public static final String SIGN_IN = "Sign in / Sign up", CONTINUE = "Continue without signing in";

    /**
     * Asks whether to sign in, at a start with a model to open: "Sign in / Sign up" (the default) or "Continue without
     * signing in", which is not remembered (AA-2); closing the dialog continues without signing in.
     */
    public static String showFullLoginPanel(){
        String[] options = new String[] {SIGN_IN, CONTINUE};
        int result = JOptionPane.showOptionDialog(null,
                """
                        Welcome to The Virtual Cell!

                        Sign in to save models to the VCell database and run simulations
                        on the VCell servers. VCell signs you in through your browser,
                        and keeps you signed in until you log out.

                        Without signing in, you can browse and open public models
                        and run them on your computer.""","Sign in to VCell",
                JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE, VCellIcons.makeIcon("/icons/vcell.png"), options, SIGN_IN);
        return result < 0 ? CONTINUE : options[result];
    }

    public static String showAcceptLoginPanel(){
        String OKAY = "Okay", CANCEL = "Cancel";
        String[] options = new String[] {OKAY, CANCEL};
        int result = JOptionPane.showOptionDialog(null, "VCell is going to redirect you to your browser to login. Do you wish to proceed?",
                "VCell Login", JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE, null, options, "Okay");
        return result < 0 ? CANCEL : options[result];
    }

    /** Whether to connect: signing in, or continuing without (AA-1: continuing connects too; offline only if it can't). */
    public static boolean doesTheUserWantToLogin(String answer){
        return switch (answer) {
            case SIGN_IN, CONTINUE, "Okay" -> true;
            default -> false;
        };
    }

    /** Whether the user chose to continue without signing in. */
    public static boolean continuesWithoutSigningIn(String answer){
        return CONTINUE.equals(answer);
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
                String result = LoginOptions.FULL_DIALOG.equals(loginOption) ? ClientLogin.showFullLoginPanel() : SIGN_IN;
                hashTable.put("login", ClientLogin.doesTheUserWantToLogin(result));
                hashTable.put(NOT_SIGNED_IN, ClientLogin.continuesWithoutSigningIn(result));
            }
        };
        return task;
    }



    /**
     * Connects as VCell starts, without asking: signed in again if the user signed in and did not log out, otherwise
     * without signing in; not at all while VCell works offline.
     */
    public static AsynchClientTask connectAtStartup(){
        return new AsynchClientTask("Checking Login...", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
            @Override
            public void run(Hashtable<String, Object> hashTable) throws Exception {
                hashTable.put("login", !WelcomeWindowManager.isWorkingOffline());
                hashTable.put(NOT_SIGNED_IN, Auth0ConnectionUtils.shouldWeShowLoginPopUp());
            }
        };
    }

    public static AsynchClientTask loginWithAuth0(Auth0ConnectionUtils auth0ConnectionUtils){
        AsynchClientTask task = new AsynchClientTask("Login With Auth0...", AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {
            @Override
            public void run(Hashtable<String, Object> hashTable) throws Exception {
                if ((boolean)hashTable.get("login")) {
                    // a new login, signed in or not, is the user's choice now: a browser sign-in still waiting from
                    // before (VCell's start, an earlier Sign in) is cancelled, and ends quietly
                    auth0ConnectionUtils.cancelPendingSignIn();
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
                        // the sign-in becomes the session's only once its VCell identity is found; until then, and if
                        // it never is, the session (not signed in, say) keeps its own client unchanged. Cancelled
                        // meanwhile (the user chose something else), it ends quietly, connecting nothing.
                        boolean committed = false;
                        try {
                            int numberOfPolls = 0;
                            while(!auth0ConnectionUtils.isSignInIdentityMapped()){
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
                            committed = auth0ConnectionUtils.commitSignIn();
                        } finally {
                            if (!committed) {
                                auth0ConnectionUtils.abandonSignIn();
                            }
                        }
                        if (!committed) {
                            throw UserCancelException.CANCEL_GENERIC; // cancelled as it was found: not the session's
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

















