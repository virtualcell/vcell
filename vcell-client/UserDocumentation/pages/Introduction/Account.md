# Account

The **Account** menu bar option allows the user to change the login status the current user of
VCell, and to manage account settings using the VCell Auth0 app.

![](../../images/AccountMenu.png)

- **Sign in...** directs the user to the [VCell Auth0 Profile page](Auth0ProfilePage.md) to sign in
  to VCell if they are not currently signed in. Signing in keeps the models you have open. While you
  are not signed in, the same sign-in is also in the status bar of every window: **Not signed in —
  Sign in** (or **Offline — Sign in** when the VCell server cannot be reached).
- **Logout** allows user to logout if they are logged in. The user will be directed to the VCell
  Auth0 site to complete the logout. After logging out, the welcome window offers to sign in again
  or to continue without signing in.
- [Manage User](Auth0ProfilePage.md) - takes the user to their Auth0 profile web page to manage
  VCell credentials.
- [Set Proxy...](SetProxy.md) - allows the user to set a Proxy if local policy prevents direct
  connection to the VCell server.
- **Reconnect (Refresh)** - allows user to reconnect to the server. The status bar displays the
  connecting status.
- [View Simulation Jobs](ViewSimStatus.md) provides a way to view and currently running, stopped or
  failed simulation jobs and to stop any jobs currently running. It needs a sign-in.
