/*
 * Copyright (C) 2024 Tobias Schoene www.yaacc.de
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA  02111-1307, USA.
 */
package de.yaacc.player;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import androidx.core.content.ContextCompat;
import de.yaacc.util.YaaccLogger;

/**
 * @author tobexyz
 */
public class PlayerServiceBroadcastReceiver extends BroadcastReceiver {

    public static String ACTION_NEXT = "de.yaacc.player.ActionNext";

    /**
     * Where the receiver is registered; the service in the app, a fake in the tests.
     */
    interface Registrar {
        void register(BroadcastReceiver receiver, IntentFilter filter);

        void unregister(BroadcastReceiver receiver);
    }

    private final PlayerService playerService;
    private final Registrar registrar;
    private boolean registered;


    public PlayerServiceBroadcastReceiver(PlayerService playerService) {
        this(playerService, new Registrar() {
            @Override
            public void register(BroadcastReceiver receiver, IntentFilter filter) {
                ContextCompat.registerReceiver(playerService, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
            }

            @Override
            public void unregister(BroadcastReceiver receiver) {
                playerService.unregisterReceiver(receiver);
            }
        });
        assert (playerService != null);
    }

    PlayerServiceBroadcastReceiver(PlayerService playerService, Registrar registrar) {
        YaaccLogger.d(this.getClass().getName(), "Starting Broadcast Receiver...");
        this.playerService = playerService;
        this.registrar = registrar;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        YaaccLogger.d(this.getClass().getName(), "Received Action: " + intent.getAction());
        if (playerService == null) return;
        YaaccLogger.d(this.getClass().getName(), "Execute Action on playerService: " + playerService);
        if (ACTION_NEXT.equals(intent.getAction())) {
            Integer playerId = intent.getIntExtra(AbstractPlayer.PLAYER_ID, -1);
            Player player = playerService.getCurrentPlayerById(playerId);
            if (player != null) {
                YaaccLogger.d(this.getClass().getName(), "Player of intent found: " + playerId + " Intent: " + intent);
                // The timer of a player: the item ended, the play mode decides what plays next
                player.onItemEnded();
            } else {
                YaaccLogger.d(this.getClass().getName(), "Player of intent not found: " + playerId + " Intent: " + intent);
            }
        }
    }

    /**
     * Registers the receiver; a second call does nothing.
     */
    public synchronized void registerReceiver() {
        if (registered) {
            return;
        }
        YaaccLogger.d(this.getClass().getName(), "Register PlayerServiceBroadcastReceiver");
        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(ACTION_NEXT);
        registrar.register(this, intentFilter);
        registered = true;
    }

    /**
     * Unregisters the receiver (the service does it when it ends); a second call, or a call for a receiver that was not
     * registered, does nothing.
     */
    public synchronized void unregisterReceiver() {
        if (!registered) {
            return;
        }
        registered = false;
        YaaccLogger.d(this.getClass().getName(), "Unregister PlayerServiceBroadcastReceiver");
        try {
            registrar.unregister(this);
        } catch (IllegalArgumentException e) {
            YaaccLogger.d(this.getClass().getName(), "The receiver was not registered any more: " + e.getMessage());
        }
    }

    public synchronized boolean isRegistered() {
        return registered;
    }

}
