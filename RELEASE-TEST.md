# Release test checklist

Run this list on one phone with Android 16 or later, before you ship a release build.
The release build is minified with R8, so class names change. Check that alarms and timers still work.

## Set up

1. Build the APK: `./gradlew :app:assembleRelease`.
2. Install it: `adb install app/build/outputs/apk/release/clock-release.apk`.
3. Open the app. Allow notifications when the app asks. The app does not ask for exact alarms:
   the system gives them to an alarm clock at install.
4. In Settings, set the snooze length to 5 minutes. The page has four rows and no permissions
   section.

The release build uses the debug signing key unless you add a `keystore.properties` file in the
project root with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. The build warns you
when it uses the debug key. Uninstall an earlier build if the signing key changes.

## Alarm ring and snooze

- [ ] Add an alarm 2 minutes from now. Lock the phone.
- [ ] The alarm rings at the right time. The ring screen shows the time and the alarm label.
- [ ] Sound and vibration work. Dismiss stops both.
- [ ] Ring the alarm again and tap **Snooze**.
- [ ] The phone rings again 5 minutes later.
- [ ] Dismiss stops it. The alarm list shows the next alarm time.
- [ ] Snooze an alarm and restart the phone. It still rings at the end of the snooze. Do the same
      with a force stop, then open the app.
- [ ] Set a one-time alarm 3 minutes from now, turn the phone off, and turn it on after that time.
      The alarm list shows the alarm as **Missed** and off. It does not ring the next day.
- [ ] Set a one-time alarm and open the app while it rings. It keeps ringing, and Snooze and
      Dismiss still work.
- [ ] Snooze an alarm, then turn it off. Open the app again: no snooze rings.
- [ ] Dismiss an alarm and stay on the Alarm tab. The line above the alarms counts down to the
      next alarm. It does not stay at "less than a minute".
- [ ] Turn an alarm off, open it, change its time and tap **Save**. It is on again.
- [ ] Set an alarm 3 minutes from now. In the phone's settings, force stop the app, then open it
      again. The alarm still rings on time.
- [ ] In Settings, set **Silence after** to 1 minute. Let an alarm ring. The sound stops after
      1 minute, not after 5. Set it back to 5 minutes afterwards.

## Alarm tab from outside the app

- [ ] Open the app and go to the Stopwatch tab.
- [ ] Tap the next alarm in the phone's status bar or notification shade.
      The app moves to the Alarm tab.
- [ ] If the phone offers an "Alarms" shortcut for this app (long press the app icon), tap it.
      The app opens on the Alarm tab.

## Turn the phone

The main screen stays upright, so turning the phone does not rebuild it. A rebuild also happens when
the phone changes the display or the font size, or when Android is low on memory. These steps check
the same thing.

- [ ] Open the next alarm from the status bar. The app shows the Alarm tab.
- [ ] Open Settings in the app. Turn the phone to landscape and back. The app still shows Settings.
      It does not jump to the Alarm tab.
- [ ] Turn on **Developer options > Don't keep activities**. Open the next alarm from the status
      bar, open Settings, press Home, then open the app again from the recent apps list.
      The app shows Settings, not the Alarm tab.
- [ ] Turn **Don't keep activities** off again.
- [ ] While an alarm rings, turn the phone to landscape and back. The sound does not stop,
      and the **Snooze** and **Dismiss** buttons are still there.

## Restart the phone

R8 renames app classes, so check that the alarm still rings after a restart.

- [ ] Set an alarm 10 minutes from now.
- [ ] Restart the phone. Do not open the app after the restart.
- [ ] The alarm rings at the right time.
- [ ] Open the app. The alarm is still on and shows its next time.
- [ ] Start a 10 minute timer, restart the phone, and do not open the app. The timer's notification appears at the end.

## A refused alarm or timer

The phone almost never refuses an alarm, so these checks show that the note is ready.

- [ ] Open the phone's Settings > Apps > Clock > Notifications. The list has a channel
      named "Alarms and timers not set". A note on this channel shows at once and makes no sound.
- [ ] If the phone ever refuses an alarm or a timer, a note appears at once. Its title is
      "Alarm not set" or "Timer not set". Its text says: "The phone did not accept it, so it
      will not ring. Open the app and set it again." Tapping the note opens the app.
- [ ] A later refusal replaces the earlier note. Only the latest one shows.
- [ ] The error also goes to the log. Run `adb logcat -s Schedule` and look for the note's title.

If notifications are turned off, the note cannot show. Only the log holds the error then.

## Timer finish

- [ ] On the Timer tab, start a 1-minute timer. Lock the phone.
- [ ] At the end, the ring screen shows "Time's up" with the timer's name, and the phone plays the
      alarm sound. The sound does not stop after a second: it plays in a loop.
- [ ] Tap **Dismiss**. The sound stops. The Timer tab shows the timer as finished.
- [ ] A notification is in the shade during the ring. If the phone did not show the ring screen,
      this notification is where you stop the timer.
- [ ] Tap the notification. The app opens on the Timer tab and shows that the timer has finished.
- [ ] Open the app, go to the Alarm tab, then tap a timer's notification.
      The app moves to the Timer tab. If a screen covers the tabs, the app goes back to the tabs.
- [ ] Start a timer and delete it before the end. Its notification goes, and no ring comes.
- [ ] Watch a timer count down its last 2 seconds. It shows "00:01" until the end, then shows
      "Time's up". It does not stop at "00:00" while the timer still runs.
- [ ] Watch the moment a timer ends while the app is open. The card changes to "Time's up"
      at once. The last second does not stay on the screen.

## Fallback note

The app makes the ring sound itself, in a small service, so the sound does not stop when the shade
opens. A note shows during the ring.

- [ ] Open the phone's Settings > Apps > Clock > Notifications. A channel named "Ringing alarms
      and timers" is in the list. It makes no sound of its own.
- [ ] Set an alarm 1 minute from now. Close the app and lock the phone. Either the ring screen
      opens, or a note shows with **Snooze** and **Dismiss**. The phone plays the sound either way.
- [ ] Pull the notification shade down while the alarm rings. The sound does not stop, and it does
      not start again from the beginning. The note is still there.
- [ ] The sound goes quiet at the **Silence after** time. The note and the ring screen stay.
- [ ] Tap **Snooze** on the note. The phone rings again after the snooze length.
- [ ] Tap **Dismiss** on the note. The sound stops. The alarm is off, or it moves to its next day.
- [ ] Swipe the note away on an unlocked phone. It comes straight back while the alarm sounds: only
      the buttons stop it.
- [ ] Start a 1 minute timer, close the app and lock the phone. If the note shows, tap
      **Dismiss**. The timer leaves the list.
- [ ] The sound is the alarm's own sound. An alarm with no sound of its own plays the phone's
      default alarm sound.
- [ ] The app's Settings has **Snooze length**, **Silence after**, **Time format** and
      **Gradual alarm volume** in its first group. No row about full screen shows. A locked phone
      opens the ring screen, not just the note.
- [ ] In the phone's Settings, turn off full screen notifications for this app, and install the
      app again. On the first start, the app shows **Permission required** with **Grant
      permission** and **Not now**. **Grant permission** opens the phone's page for this app's
      full screen notifications. Turn the permission on there, come back, and start the app
      again: no prompt shows.
- [ ] With the permission off, close and open the app again. The first start prompt does not
      come back. Turn an alarm on: the prompt does come back, once per set alarm.
- [ ] A phone that is unlocked shows the note only. Android does not let an app take over an
      unlocked screen for a note; tap the note to see the ring screen.
- [ ] Tap the note. The ring screen opens. The alarm keeps ringing: a touch never stops it.
- [ ] Tap anywhere on the note, outside its buttons. The alarm is still on: its switch is still
      on, or it shows its next day. Only **Snooze** and **Dismiss** stop it.
- [ ] Open the app during a ring and close the ring screen with the phone's back gesture. The ring
      stops at once, and it does not come back.
- [ ] In the phone's Settings, do not allow full screen alarms for this app, and set an alarm 1
      minute from now. Lock the phone. The phone does not take over the screen: the note rings in
      the shade and the status bar. Tap the note, then **Dismiss**. Allow it again afterwards.

## Timer tab

- [ ] With no timer set and no saved timer, the tab shows "No timers" and "Tap + to set a timer."
- [ ] The "+" button sits at the bottom right, with or without a timer.
- [ ] Tap "+". The wheels and the name field show, with **Start** and **Save timer**.
- [ ] Leave the wheels at 0:00:00. **Start** and **Save timer** are not active.
- [ ] Tap "+" again. The wheels close.

## Saved timers

- [ ] Tap "+", set 0:07:00, type "Egg" and tap **Save timer**. The wheels close.
- [ ] Tap "+", set 0:40:00, type "Hair dye" and tap **Save timer**. The wheels close.
- [ ] Both show under **Saved timers**. Close the app and open it again: both are still there.
- [ ] Tap **Start** on "Egg". Its card under **Timers** grows, the time shows large, and it counts
      down. **Pause** and **Delete** sit under it.
- [ ] Tap **Start** on "Hair dye". Its card grows too. Both timers count down at the same time,
      each in its own large card.
- [ ] Tap **Pause** on "Egg". Its card shrinks to the small size, and **Resume** shows.
- [ ] Tap **Resume**. The card grows again and counts on from where it stopped.
- [ ] Tap the bin on "Hair dye". It leaves the list.
- [ ] Tap "+" while a timer runs. The wheels show above the large card. Tap "+" again: they close.
- [ ] Let a timer reach 0. Its card shrinks and shows "Time's up".
- [ ] Lock the phone. Each timer gives its own notification, with its own name, at its own end.
- [ ] Pause a running timer, then resume it. The time left is right.
- [ ] Delete a saved timer. It is gone after the app restarts.
- [ ] Tap **Dismiss** on a finished timer. It leaves the list.
- [ ] Use the phone with the app open and let a timer reach 0 while it rings as a small card.
      Tap **Dismiss** on its card in the Timer tab. The sound stops and the ring note goes.

## Alarm sound

- [ ] Open an alarm. The **Sound** row shows the phone's default alarm sound.
- [ ] Tap the row. The picker lists the alarm sounds on the phone, with the default marked.
- [ ] Tap a sound in the list. It plays at once, and the previous sound stops.
- [ ] Close the picker while a sound plays. The sound stops.
- [ ] Choose another sound and save the alarm. The row shows that sound.
- [ ] Let the alarm ring: it plays the chosen sound.
- [ ] In the picker, tap **Change in Sound & vibration**. The phone's Sound & vibration settings open.
- [ ] Set the phone's alarm sound there, use an alarm with **System default**, and check that it plays the new sound.
- [ ] Set an alarm on a phone where the chosen sound has been removed (or change the sound file). The alarm still rings with the default sound.

## Search screen

- [ ] Tap the pill at the top of any tab. It says "Search", and the search screen opens.
- [ ] Type a letter. The list shows only alarms that match, by time, day or label.
- [ ] Type the name of a timer, such as "Egg". That timer shows in the list too, with its length.
- [ ] Type a timer's length, such as "0:07". The timer shows.
- [ ] Each timer result says what it is doing: **Running**, **Paused**, **Time's up** or **Saved**.
      Each alarm result says **On** or **Off**.
- [ ] Tap a timer in the list. The app opens the Timer tab, scrolls to that timer and rings it.
      The ring stays until the card is on screen, then goes about 2 seconds later.
- [ ] Tap a timer that sits low in a long list. The app scrolls to it before the ring goes.
- [ ] Tap an alarm in the list. The app opens the Alarm tab and rings that alarm.
- [ ] Type text that matches nothing. The screen shows the empty message.
- [ ] The clear button empties the field. The back arrow returns to the tabs.

## Clock tab (world clock)

- [ ] **Your time** shows the time where the phone is, the place, the time zone and the offset,
      and the date under them. It has no card around it. Only the places below are cards.
- [ ] The places below show their own time and offset. A place on another day shows "+1 day" or
      "-1 day".
- [ ] Tap **Add place**. The list opens. Type "tok" and pick Tokyo. The card appears in the list.
- [ ] Remove a place with its X button. It leaves the list. Close the app and open it again: it
      is still gone.
- [ ] Remove every place. The empty message shows, with an **Add place** button.
- [ ] Turn on the screen reader (TalkBack). Move through a place card. The card's time is read
      out, and the X button is a separate item that you can tap on its own. Tapping the card
      does not remove the place.
- [ ] Set the screen reader off again. The other checks need no screen reader.

## Voice assistants and other apps

- [ ] Ask the phone's assistant to "set an alarm for 7:15 AM". If it asks which app to use, pick
      Clock. The alarm shows in the Alarm tab, switched on. Ask again: it is not added twice.
- [ ] Ask for "an alarm" with no time. The new-alarm screen opens.
- [ ] Ask to "set a timer for 2 minutes". It runs in the Timer tab and rings at the end.
- [ ] While it rings, ask to "stop the timer". The sound stops and the card says "Time's up".
- [ ] Ask for "a timer" with no length. The Timer tab opens with the wheels out.
- [ ] Let an alarm ring and ask to "snooze". It rings again after the snooze length.
- [ ] Let an alarm ring and ask to "dismiss the alarm". It stops.
- [ ] Ask to "turn off my 7:15 alarm". That alarm is switched off.

## Running timer and stopwatch notifications

- [ ] Start a 5 minute timer and leave the app. The shade shows the timer counting down, large,
      with **Pause**, **+1 min** and **Delete**. It makes no sound.
- [ ] Tap **+1 min**. The time left grows by a minute, in the note and in the app.
- [ ] Tap **Pause**. The note stands still and shows **Resume**, **Reset** and **Delete**.
- [ ] Tap **Reset**. The note goes, and the timer card is back at its full length.
- [ ] Start a timer and tap **Delete** on its note. The note goes, the timer leaves the Timer tab,
      and it never rings. Do the same with a paused timer.
- [ ] Pause a timer and swipe its note away. The timer leaves the Timer tab. Force stop the app
      and open it again, then restart the phone: the timer and its note do not come back.
- [ ] Start a 10 minute timer and the stopwatch, force stop the app, restart the phone and then open
      the app. The timer shows the right time left, and the stopwatch has kept counting.
- [ ] Swipe a running timer's note away. The timer still counts in the Timer tab, and still rings.
- [ ] Lock the phone while a timer runs. The note shows on the lock screen.
- [ ] Let a timer end. Its countdown note goes, and the ring note takes its place; it never
      counts below 0.
- [ ] Start the stopwatch and leave the app. The shade shows it counting up, with **Pause** and
      **Lap**. Tap **Lap** twice: the note says "2 laps", and the app shows both laps.
- [ ] Tap **Pause**, then **Reset**. The note goes, and the app's stopwatch is at 0.
- [ ] Start the stopwatch, force stop the app, and open it again. The stopwatch still runs.
- [ ] Start the stopwatch and restart the phone. After the restart its note is back and the time
      counts on from where it was.
- [ ] Start the stopwatch, tap **Lap**, tap **Pause** and swipe its note away. Force stop the app
      and open it again, then restart the phone: the note does not come back. The Stopwatch tab
      still shows the time, paused, with its lap.

## +1 minute

- [ ] On a running timer's card, tap **+1 min**. A minute is added.
- [ ] Let a timer end and ring. On the ring screen, tap **+1 min**. The sound stops, and the timer
      counts down one more minute, then rings again.
- [ ] Let a timer ring with the phone unlocked. The ring note has **+1 min** too.
- [ ] On a finished timer's card ("Time's up"), tap **+1 min**. It counts down a minute.

## Upcoming alarm and skip

- [ ] Set an alarm 1 hour from now. A quiet "Upcoming alarm" note shows at once, with the day,
      time and label, and **Dismiss now**.
- [ ] Set an alarm 3 hours from now. No note yet; it shows about 2 hours before.
- [ ] Tap **Dismiss now** on a one-time alarm. The note goes and the alarm is switched off.
- [ ] Tap **Dismiss now** on an every-day alarm. The note goes, the alarm stays on, and its card
      says "Skipping" with today's day. The next alarm line moves to the day after.
- [ ] On a repeating alarm's card, tap **Skip next**, then **Undo**. The next alarm line moves to
      the following day and back.
- [ ] Swipe an "Upcoming alarm" note away, then close the app and open it again. The note does not
      come back, and the alarm still rings.
- [ ] When an alarm rings, its upcoming note goes.

## Volume buttons

- [ ] In Settings, set **Volume buttons on a ringing alarm** to **Snooze**. Let an alarm ring
      with the phone locked and press a volume button. It snoozes, and the volume does not change.
- [ ] Set it to **Dismiss** and try again. The alarm is dismissed.
- [ ] Set it to **Change volume**. The buttons change the volume and the alarm keeps ringing.
- [ ] With **Snooze** chosen, ring an alarm whose snooze is off. The buttons change the volume.

## Timer sound

- [ ] In Settings, open **Timer sound** and pick a sound. A short preview plays.
- [ ] Let a timer end. It plays that sound. An alarm still plays its own sound.
- [ ] Pick the default again. A timer plays the phone's default alarm sound.

## Home time

- [ ] In the phone's settings, set the time zone by hand to one that is not your home. Open the
      app. The Clock tab shows a **Home** card with your home city and its time.
- [ ] Set the phone's time zone back. The **Home** card goes.
- [ ] In Settings, turn **Automatic home clock** off while away. The card goes.
- [ ] In Settings, open **Home time zone**, search for a city and pick it.

## Screen saver

- [ ] In the app's Settings, tap **Screen saver**. The phone's screen saver settings open. Pick
      **Clock** and tap **Preview**.
- [ ] The screen is black with the time in large seven-segment digits in the theme's colour, the
      unlit segments faint behind them. The colon blinks each second.
- [ ] The date and the next alarm show under the time. In 12-hour time, AM or PM shows by the
      digits and the first digit is dark before 10.
- [ ] Leave it for a few minutes. The clock moves a little each minute.
- [ ] Change the wallpaper. The digits take its colour next time.
- [ ] Touch the screen. The screen saver ends.

## Widgets

- [ ] Long press the home screen and open the widgets. Clock has **Digital clock**, **Analog
      clock**, **Next alarm** and **World clocks**, each with a live preview.
- [ ] Place each one. They use the wallpaper's colours, in light and dark mode.
- [ ] Resize the digital clock from 1×1 to 5×3. The time grows to fill it. When there is room the
      date shows, then the next alarm under it.
- [ ] Resize the analog clock. The face stays round and as large as the smaller side.
- [ ] Next alarm shows the time of the next alarm, its day and its label. Turn that alarm off:
      the widget moves to the next one, or says "No alarms".
- [ ] World clocks shows the first places on the Clock tab, more as it grows taller, each with its
      own time. Add or remove a place in the app: the widget follows.
- [ ] Change **Time format** in Settings. The widgets follow it.
- [ ] Tap each widget. The app opens; Next alarm opens on the Alarm tab.

## App icon

- [ ] The launcher shows a white clock face on deep pink, the same size and style as Contacts,
      Dialtone and Calendar.
- [ ] Turn on themed icons in the wallpaper settings. The icon takes the theme's colours like the
      other apps.

## Dark mode

Set the phone to dark mode. Check each screen. Text must be light and clear. No black text on a dark page.

- [ ] Clock tab, with **Your time** and the places
- [ ] Alarm list
- [ ] Timer
- [ ] Stopwatch
- [ ] Alarm edit screen (add an alarm)
- [ ] Search screen
- [ ] Settings
- [ ] Ring screen (start an alarm)

Set the phone back to light mode and check the same screens.
