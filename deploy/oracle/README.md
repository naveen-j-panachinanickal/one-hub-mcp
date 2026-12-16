# Run One Hub on an Oracle Cloud free server

This puts One Hub on an always-on server so claude.ai (web and the phone app) can use it
as a custom connector, even when your PC is off.

## How it fits together

```
Claude (phone / web)  ->  https://<ip-with-dashes>.sslip.io/mcp
                             |  Caddy: free HTTPS certificate, forwards to localhost
                             v
                          One Hub (systemd service, port 8787, HTTP mode)
                             |  secrets in /var/lib/one-hub
                             v
                          Gmail API
```

- **sslip.io** turns an IP into a hostname for free (`1-2-3-4.sslip.io` points to `1.2.3.4`),
  so you don't need to buy a domain.
- **Caddy** gets and renews the HTTPS certificate by itself.
- **systemd** starts One Hub at boot and restarts it if it crashes.

## One-time server setup

1. Oracle Cloud console → Compute → Instances → Create instance.
   - Image: Canonical Ubuntu 24.04. Shape: `VM.Standard.A1.Flex` (1 OCPU, 6 GB) if available,
     else `VM.Standard.E2.1.Micro`. Both are Always Free.
   - Save the private SSH key it offers to download.
2. Its subnet's security list → add Ingress rules for TCP 80 and 443 from `0.0.0.0/0`.
3. From the repo folder on your PC:

   ```powershell
   .\deploy\oracle\deploy.ps1 -Ip <public-ip> -Key <path-to-private-key>
   ```

   It builds the jar, uploads it with your Google client and Gmail token from `~\.one-hub`,
   and runs `setup-server.sh` on the server. It asks once for the hub password.
4. claude.ai → Settings → Connectors → Add custom connector → URL printed by the script.
   Connect, type the hub password, approve. It now works in the phone app too.

## Every 7 days (while the Google app is in Testing mode)

```powershell
java -jar target\one-hub.jar link-gmail
.\deploy\oracle\deploy.ps1 -Ip <public-ip> -Key <key> -SecretsOnly
```

## Useful server commands

`sudo systemctl status one-hub` · `sudo journalctl -u one-hub -f` · `sudo systemctl restart one-hub`
