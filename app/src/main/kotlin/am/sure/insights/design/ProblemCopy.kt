package am.sure.insights.design

import am.sure.core.api.Problem

fun Problem.wording(): String = when (this) {
    Problem.Address -> "Enter an HTTPS server address without credentials, a query or a fragment."
    Problem.Paused -> "Sync is paused. This build can connect only to the demo."
    Problem.Offline -> "Sure is offline. Check your connection and try again."
    Problem.Timeout -> "The server took too long to answer."
    Problem.Dns -> "That server name couldn’t be found."
    Problem.Refused -> "The server refused the connection. Check its address and port."
    Problem.Certificate -> "The secure connection failed. Check the server certificate."
    Problem.Gateway -> "A sign-in gateway is blocking the app. Check your server’s proxy settings."
    Problem.Moved -> "The server moved to another address. Confirm its address before signing in."
    Problem.SignIn -> "Sure didn’t accept these credentials. Sign in again."
    Problem.CodeRequired -> "Enter the latest verification code from your authenticator."
    Problem.Scope -> "This sign-in doesn’t have permission for that action."
    Problem.Preview -> "Turn on Preview Features in Sure to see insights."
    Problem.Unavailable -> "This feature isn’t available here."
    Problem.InvalidInput -> "Check the details and try again."
    Problem.Conflict -> "Sure can’t make this change yet. Refresh and try again."
    Problem.RateLimited -> "Too many requests. Try again later."
    Problem.Server -> "Sure couldn’t complete the request. Try again later."
    Problem.Malformed -> "Sure sent an unexpected response. Check the server version."
    Problem.Storage -> "The app couldn’t read or save private data on this device."
    Problem.Pending -> "Still processing. Refresh to check progress."
    Problem.TooLarge -> "This file or response is too large."
    Problem.InviteRequired -> "This server requires a valid invitation code."
    Problem.Browser -> "Couldn’t finish browser sign-in. Try again."
    Problem.AccountLink -> "This server can’t link an account that needs a verification code."
    Problem.StaleSession -> "The connection changed. Open this screen again."
}
