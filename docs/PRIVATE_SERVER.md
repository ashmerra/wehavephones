# Pars-WoW mobile (Cataclysm 4.3.4, build 15595)

The app is locked to the Pars-WoW server. Compiled into `ServerConfig.java` (not changeable by a
file or by the API): API `https://api.pars-wow.ir`, realmlist `81.12.50.225`, client folder `ParsWoW`.

## Flow
1. **Sign in / Create account** in the app. It calls the same API as the website and the WPF
   launcher: `POST /api/auth/login`, `/api/auth/register`, `/api/auth/forgot-password`
   (ApiResponse envelope; `data.account.username` is the game account). The register form uses the
   website's rules (username 3-16 letters/digits, 8-16 char password with lower/upper/digit/symbol,
   phone 09xxxxxxxxx).
2. **Import game files**: copy the Pars-WoW client folder (with `Data` and `Wow.exe` and/or
   `Wow-64.exe`) to the phone's `Download/ParsWoW`, then Setup > Import game files.
3. **Play**: writes `Data/<locale>/realmlist.wtf` and `WTF/Config.wtf` (realm, account name,
   graphics API), starts `Wow.exe` (32-bit) or `Wow-64.exe` (64-bit) and, if "Log me into the game
   automatically" is on, types the password into the login screen after 25 s.

## Pars-WoW client check
Set `REQUIRED_CLIENT_FILE` in `ServerConfig.java` to a file only your client has (for example
`Data/patch-P.MPQ`). Empty = any 4.3.4 client with Data + Wow.exe is accepted.

## Tuning without a rebuild
`files/wehavephones/server-config.json` in the app's private storage may hold only
`{"gxApi":"d3d9|d3d11|opengl","autoLoginDelaySeconds":25}`.

## Limits (be honest with yourself)
The app cannot stop someone from running the client on a PC or from modifying the APK. The real
server-side protection is the game server itself (build 15595 + your accounts).
