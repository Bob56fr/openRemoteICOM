# Operator guide — openRemoteTRXLan

*Version française : [guide-operateur.md](guide-operateur.md).*

openRemoteTRXLan controls a network-capable Icom transceiver straight from the phone, with no computer at the
station. This guide explains how to prepare it, how to transmit safely, and **what happens when things go wrong**.

## 1. What you need

- An Icom radio with a network port. Tested: **IC-7300MK2**. Others (IC-705, IC-9700, IC-7610, IC-905…) will follow.
- An Android 10 or later phone.
- Your home network, or your own VPN to reach it from away (for example WireGuard on your router).
- An amateur radio licence to transmit. **First tests into a dummy load.**

## 2. Preparing the radio

1. Connect the radio to your home network. Give it a fixed address, or reserve it in your router.
2. In the radio's network settings (see its manual, "network" / RS-BA1 section): enable remote control over the
   network and create an account (user name and password). The control port is 50001.
3. **One program at a time**: RS-BA1, wfview or any other app connected to the radio must be closed first.

Nothing else is needed: the app checks the rest when it connects.

## 3. First connection

1. Add the radio: address, account, password. The password is encrypted on the phone.
2. At every connection, the **first command is "PTT off"**: the radio returns to receive if it was transmitting.
3. The app reads the radio's settings and offers to fix, with one tap, those that prevent safe transmitting:
   - modulation source (DATA OFF MOD) on **LAN**;
   - VOX off;
   - radio time-out timer (TOT) on **3 min**.
4. These settings are **restored when you leave**. The modulation source is never left on LAN: you get the original
   one back (MIC + ACC for example), or MIC if it was not known.

## 4. Transmitting

- First allow transmitting (padlock). After every connection it is locked again.
- **PTT is a toggle**: one tap to transmit, one tap to return to receive. Never press-and-hold.
- **STOP**, always shown, ends the transmission at once.
- **App TOT**: 60 s by default, 30 to 150 s (Settings). Beep 10 s before, countdown.
- In FM and AM, power is reduced to **25 W** before transmitting.
- Transmitting is **refused**, with the reason shown, when:
  - the frequency read back from the radio is outside the allowed bands (Settings > Transmit bands), or unreadable;
  - the radio is in a DATA mode ("Switch to USB" is offered);
  - the radio's TOT is OFF or unreadable (a fix is offered);
  - the radio state could not be read back. **When in doubt, no transmission.**

## 5. What returns the radio to receive

- STOP, a second PTT tap, the end of the app TOT;
- no microphone audio for 500 ms (watchdog);
- the app goes to the background, or the screen locks (except with Android Auto);
- a network change, an incoming call;
- the frequency leaving the allowed bands, a DATA mode, the tuner switching off.

## 6. Limits, measured (P0 test)

Without hardware at the station, **some protections depend on the radio itself**, as with RS-BA1.

| Case | What the radio does |
|---|---|
| Phone killed, network cut or frozen while transmitting | **The radio keeps transmitting until its own TOT (3 min)**, then stops (measured 2026-11-30). |
| Radio TOT set to OFF | The app refuses to transmit and offers to set it. |
| Reconnecting after a crash | The radio may refuse a new session for several minutes (more than 10 min measured). |
| Menu setting over the network | Applied at once and read back by the app. |
| RS-BA1 | Also sets DATA OFF MOD to LAN when connecting and restores it when leaving. |

The app's transmit tests, into a dummy load: receive read back **0.5 to 0.6 s** after the microphone stops; in FM,
power reduced to 25 W and read back **before** transmitting.

**So**: keep the radio TOT at 3 min, and for serious mobile use prefer a station (openRemoteTRX, free), whose
safety depends neither on the phone nor on 4G.

## 7. In the car (Android Auto)

- Plug in the phone: the car screen offers PTT, STOP, padlock and favourites.
- Only Android Auto allows transmitting with a locked screen or with the app in the background.
- While driving, the phone's on-screen PTT is disabled: transmit from the car screen, the steering-wheel buttons or
  a Bluetooth button.

## 8. DX Cluster

Settings > DX Cluster: your callsigns (amateur, CB), servers, filters. While linked to the radio, the phone receives
spots and shows them on the waterfall; one tap does the QSY (never in a DATA mode, never while transmitting).

## 9. Audio tab

- Roger beep at the intended end of a transmission (never on a safety return to receive).
- Received audio level (phone), LAN modulation level (radio), squelch on the LAN audio.
- **Replay of received audio**: record the reception (at most the TOT minus 5 s), then transmit it, through a normal
  transmission (padlock, bands, TOT). End of the recording = STOP. Check that retransmission is allowed by your
  regulations.

## 10. Away from home

Use **your own VPN**. Opening the radio's ports to the Internet is not recommended: Icom's protocol encrypts neither
the account nor the audio.

## 11. Support

Settings > Support: <https://rf-diy.com> and the GitHub discussions
(<https://github.com/Bob56fr/openRemoteTRXLan/discussions>).
