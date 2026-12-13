# Private server build (Cataclysm 4.3.4, build 15595)

This fork replaces Battle.net with the server website's login and starts the
4.3.4 client directly (`Wow.exe` 32-bit or `Wow-64.exe` 64-bit).

## 1. Configure (one file)
Edit `app/src/wehavephones/assets/wehavephones/server-config.json` before building:
`siteUrl` (must be HTTPS), `loginEndpoint`, `registerUrl`, `forgotPasswordUrl`, `realmlist`,
`clientFolder` (default `WoW434`), `gxApi` (`d3d9` default, or `d3d11` / `opengl`).
For testing without rebuilding, put a file with the same name and only the keys to change in
`files/wehavephones/server-config.json` of the app.

## 2. Website login API
`POST <siteUrl><loginEndpoint>`, body `{"username":"...","password":"..."}`.
Success: `{"success":true,"account":"GAMEACCOUNT","token":"any-string"}`
(`account` defaults to the typed name; optional `realmlist`, `message`).
Failure: `{"success":false,"message":"Wrong password"}` or HTTP 401/403.

Minimal PHP example (adapt table/column names and the hash to your core; this one checks
the classic `sha_pass_hash`):

```php
<?php
header('Content-Type: application/json');
$in = json_decode(file_get_contents('php://input'), true);
$u = strtoupper(trim($in['username'] ?? '')); $p = strtoupper($in['password'] ?? '');
$db = new PDO('mysql:host=127.0.0.1;dbname=auth;charset=utf8mb4', 'USER', 'PASS');
$s = $db->prepare('SELECT username, sha_pass_hash FROM account WHERE username = ?');
$s->execute([$u]); $row = $s->fetch(PDO::FETCH_ASSOC);
if ($row && hash_equals(strtoupper($row['sha_pass_hash']), strtoupper(sha1($u . ':' . $p)))) {
    echo json_encode(['success' => true, 'account' => $row['username'], 'token' => bin2hex(random_bytes(16))]);
} else {
    http_response_code(401);
    echo json_encode(['success' => false, 'message' => 'Wrong account name or password']);
}
```
Add rate limiting on this endpoint.

## 3. Game files
Copy the whole 4.3.4 client folder (must contain `Data` and `Wow.exe` or `Wow-64.exe`) to the
phone's `Download/WoW434`, then Setup > Import game files. Play writes `realmlist.wtf` and
`WTF/Config.wtf` (account name, graphics API, window size) before every start.
In the app, Game client = Automatic / 32-bit / 64-bit.

## 4. Auto login
With "Log me into the game automatically" ticked, the password is stored encrypted
(Android Keystore) and typed into the login screen after `autoLoginDelaySeconds`.
Passwords with non-US-keyboard characters are not typed (you enter them in game).

## Not done yet
Add-ons screen is hidden; Battle.net classes are still in the tree but unused.
