# The group manager role in YAACC (the controller side)

Background: a Sendspin server decides which players it plays to. The role `_yaacc_group@v1` (specified in https://github.com/tobexyz/yaacc-roles-for-sendspin, `roles/group/v1.md`) lets a controller manage that list on a server that offers the role: add a player by its address, let one go, and, on servers that run several groups, move a player or rename a group. The first server that offers it is `esp-multiroom-server` (one group, add and remove only).

## Requirements

- G1. The controller session lists `_yaacc_group@v1` in its `client/hello`. A server that does not know the role ignores it (the specification: roles a server does not support are not activated). Servers that activate it send the state.
- G2. A state that breaks a rule of the role (see the schema and `tools/check.py` of the roles repository) is ignored as a whole; the last good state stays. A bad state never ends the connection.
- G3. The app reads the state (groups with their players, pending players with their error, the commands the server offers now, the limits) from the card's server control, and sends `add_player`, `remove_player`, `move_player` and `rename_group` only if the server offers the command in its latest state and the role is active.
- G4. The card of a server that offers the role has the link button of the other cards. Its sheet has a tick for each player (the players of the group shown, the players the server is connecting to with the reason if one failed, the players this phone found); Apply adds, removes (only `removable` players) and moves (only if offered); a choice of the group and Rename appear only if the server offers more than one group or rename.
- G5. The players this phone found on the network (mDNS) that the server does not have are unticked lines; "Add player" takes an address (`host` or `host:port`). A player is added to the group the user is looking at (the `group_id` of the group, if a group exists: a server that runs one group needs it).
- G6. The result of a command is what the next state shows; the sheet follows the state and has no answer to wait for. A command that is not accepted shows nothing; the sheet says nothing either.
- G7. The commands are written on the command thread, never on the main thread (as every other command of the session).
- G8. Texts that come from the network (names, errors) are cleaned like the other texts of the card (`SendspinRowText.clean`).
- G9. Tests first: the message layer is tested with the examples of the roles repository (copied into the test resources with their source commit); the session against a fake server; the pure rules of the sheet (what is offered, the address a user typed) in JVM tests.

## Out of scope (for now)

- A server that is paired with this phone only: the specification recommends serving the role to paired clients, and the app does not check it.
- The role on the connection of this phone's player (a server that keeps one connection per client, such as Music Assistant, does not offer the role anyway).
