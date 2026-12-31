package io.github.duxanator.whocalls;

import android.Manifest;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.ContactsContract;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.duxanator.whocalls.Glyph.Shape;

public final class MainActivity extends Ui {
    private final Updates updates = new Updates(this);

    private android.app.AlertDialog news;

    @Override protected void onStart() {
        super.onStart();
        if (news != null && news.isShowing()) return;
        var prefs = Settings.prefs(this);
        if (prefs.getInt("newsVersion", 0) < BuildConfig.VERSION_CODE) {
            var changes = new android.widget.TextView(this);
            changes.setTextSize(21);
            int pad = (int)(24 * getResources().getDisplayMetrics().density);
            changes.setPadding(pad,pad,pad,pad);
            String restore = new Settings(this).hasPreviousVoice()
                    ? "\n\nПрежний темп и высоту можно вернуть в разделе «Голос и громкость»." : "";
            changes.setText("Канал гарнитуры теперь выбирается автоматически.\n\n"
                    + "По умолчанию голос звучит в обычном темпе и без усиления высоких частот. "
                    + "Режим «На улице» можно включить вручную." + restore);
            var scroll = new android.widget.ScrollView(this);
            scroll.addView(changes);
            news = new android.app.AlertDialog.Builder(this).setTitle("Что нового · " + BuildConfig.VERSION_NAME)
                    .setView(scroll).setCancelable(false)
                    .setPositiveButton("Понятно", (dialog, which) -> {
                        prefs.edit().putInt("newsVersion", BuildConfig.VERSION_CODE).apply();
                        if (resumed) updates.start();
                    }).show();
        } else updates.start();
    }
    private enum Page { HOME, ACCESS, DEVICES, UNKNOWN, VOICE, TEST, DIAG }
    private final ArrayDeque<Page> history = new ArrayDeque<>();
    private Page page = Page.HOME;
    private Settings s;
    private int testMode;
    private String testName = "Лена", testNumber = "+7 962 123-57-57";
    private boolean playing, resumed;
    private HandsFree profile;
    private java.util.List<HandsFree.Headset> headsets = java.util.List.of();

    private boolean waitingForSco() {
        return headsets.stream().anyMatch(h -> s.device.isEmpty() || s.device.equals(h.key()));
    }

    private static String availableHeadset(java.util.List<Routes.Endpoint> routes) {
        var first = routes.get(0);
        if (routes.size() == 1 || (!first.key().isEmpty()
                && routes.stream().allMatch(e -> first.key().equals(e.key())))) return first.name();
        return "Доступно несколько каналов";
    }
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView debugCache;
    private final Runnable devicesChanged = () -> {
        if (resumed && (page == Page.HOME || page == Page.DEVICES || page == Page.DIAG)) redraw(false);
    };
    private final AudioDeviceCallback deviceCallback = new AudioDeviceCallback() {
        private void refresh() {
            if (profile != null) profile.refresh();
            main.removeCallbacks(devicesChanged);
            main.postDelayed(devicesChanged,250);
        }
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) { refresh(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) { refresh(); }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            page = Page.valueOf(state.getString("page","HOME"));
            if (page != Page.HOME) history.push(Page.HOME);
            testMode = state.getInt("testMode",0);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::back);
        }

    }

    @Override protected void onSaveInstanceState(Bundle bundle) {
        super.onSaveInstanceState(bundle);
        bundle.putString("page", page.name());
        bundle.putInt("testMode",testMode);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        NameJob.schedule(this,false);
        profile = new HandsFree(this, devices -> runOnUiThread(() -> {
            if (!resumed || headsets.equals(devices)) return;
            headsets = devices;
            devicesChanged.run();
        }));
        if (!profile.start()) headsets = java.util.List.of();
        getSystemService(AudioManager.class).registerAudioDeviceCallback(deviceCallback, main);
        redraw(false);
    }

    @Override protected void onPause() {
        resumed = false;
        if (profile != null) profile.close();
        profile = null;
        getSystemService(AudioManager.class).unregisterAudioDeviceCallback(deviceCallback);
        if (main.hasCallbacks(rebuildVoice)) NameJob.schedule(this,true);
        main.removeCallbacksAndMessages(null);
        super.onPause();
    }

    @Override protected void onStop() {
        updates.stop();
        Announcements.stopPreview();
        super.onStop();
    }

    // API 33+ uses the dispatcher registered in onCreate. This override is for 31 and 32.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed() { back(); }
    private void back() {
        if (history.isEmpty()) { finish(); return; }
        stopTest();
        page = history.pop();
        redraw(true);
    }

    private void go(Page next) {
        stopTest();
        if (next != page) history.push(page);
        page = next;
        redraw(true);
    }

    private void redraw(boolean top) {
        int position = top ? 0 : scroll.getScrollY();
        s = new Settings(this);
        setVolumeControlStream(page == Page.VOICE || page == Page.TEST
                ? s.stream.type : AudioManager.USE_DEFAULT_STREAM_TYPE);
        body.removeAllViews();
        debugCache = null;
        switch (page) {
            case HOME -> home();
            case ACCESS -> permissions();
            case DEVICES -> devices();
            case UNKNOWN -> unknown();
            case VOICE -> voice();
            case TEST -> test();
            case DIAG -> diagnostics();
        }
        scroll.post(() -> scroll.scrollTo(0,position));
    }

    private void home() {
        heading("Кто звонит?", null, () -> go(Page.DIAG));
        boolean ready = Access.ready(this);
        var routes = Routes.available(this,s.device);
        boolean connected = !routes.isEmpty();
        LinearLayout banner = group(18);
        var background = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                s.enabled ? new int[]{0xFF163DCB,0xFF3868EE} : new int[]{0xFF3A4763,0xFF566686});
        background.setCornerRadius(dp(26));
        banner.setBackground(background);
        banner.setPadding(dp(20),dp(10),dp(20),dp(18));
        LinearLayout top = add(banner,horizontal(),0);
        top.addView(text("Озвучивание",19,white,650),grow());
        top.addView(toggle("Озвучивание звонков", s.enabled, true, value -> {
            Settings.prefs(this).edit().putBoolean("enabled", value).apply();
            if (!value) Announcements.cancel();
            NameJob.schedule(this,false);
            redraw(false);
        }));
        LinearLayout status = add(banner,horizontal(),6);
        LinearLayout labels = vertical();
        status.addView(labels,grow());
        String title = !s.enabled ? "Выключено" : !ready ? "Нужен доступ" :
                !connected ? (waitingForSco() ? "Нет аудиоканала" : "Нет гарнитуры") : "Всё готово";
        String detail = !s.enabled ? "Включите, чтобы слышать имена" :
                !ready ? "Разрешите определять звонки и контакты" :
                !connected ? (waitingForSco() ? "Проверьте при входящем звонке" : "Озвучивание ждёт подключения") : availableHeadset(routes);
        TextView headline = add(labels,text(title,23,white,710),0);
        headline.setLetterSpacing(-0.02f);
        add(labels,text(detail,14,0xFFE0EBFF,440),6);
        gap(status,8);
        int art = getResources().getConfiguration().screenWidthDp < 375 ? 72 : 93;
        status.addView(new HeadsetArt(this),box(art,art));
        add(banner, button(ready ? "Проверить звук" : "Настроить доступ",
                ready ? Shape.PLAY : Shape.SHIELD,true, () -> go(ready ? Page.TEST : Page.ACCESS)),17);

        section("Входящие звонки");
        LinearLayout calls = group(10);
        row(calls,Shape.HEADSET,"Гарнитура",s.device.isEmpty() ? "Любая подключённая" : s.deviceName,
                () -> go(Page.DEVICES));
        row(calls,Shape.USER,"Незнакомые номера",s.mode.label,() -> go(Page.UNKNOWN));
        var repeat = toggle("Повторный звонок",s.repeat,false,on -> {
            Settings.prefs(this).edit().putBoolean("repeat",on).apply();
            if (!on) Privacy.clearHistory(this);
        });
        repeat.setEnabled(s.mode != CallerText.Mode.QUIET);
        row(calls,Shape.REPEAT,"Повторный звонок",s.mode == CallerText.Mode.QUIET ?
                "Незнакомые номера отключены" : "Если перезвонят за 10 минут",
                s.mode == CallerText.Mode.QUIET ? null : repeat::toggle,repeat);
        note("Имя прозвучит один раз, как записано в контактах.",10);
        section("Речь");
        LinearLayout speech = group(10);
        row(speech,Shape.VOICE,"Голос и громкость",s.voiceName() + "  ·  " + s.volume + " %",() -> go(Page.VOICE));
        row(speech,Shape.TIME,"Задержка",delayLabel(s.delay),this::delayDialog);
        if (!ready) add(body,button("Проверить звук",Shape.PLAY,false,() -> go(Page.TEST)),16);
        LinearLayout tools = group(18);
        row(tools,Shape.PULSE,"Диагностика","Фоновая работа и история",() -> go(Page.DIAG));
    }

    private String delayLabel(int seconds) { return seconds == 0 ? "Без задержки" : seconds + " с"; }
    private void delayDialog() {
        String[] list = new String[6];
        for (int i=0; i<list.length; i++) list[i] = delayLabel(i);
        new AlertDialog.Builder(this).setTitle("Задержка речи").setSingleChoiceItems(list, s.delay,
                (dialog,which) -> {
                    Settings.prefs(this).edit().putInt("delay",which).apply();
                    dialog.dismiss(); redraw(false);
                }).setNegativeButton("Отмена",null).show();
    }

    private void devices() {
        heading("Гарнитура",this::back,null);
        note("Речь идёт только в наушники или гарнитуру. Обычная мелодия звонка остаётся без изменений.",18);
        LinearLayout list = group(18);
        row(list, Shape.HEADSET,"Любая гарнитура","Bluetooth, проводная или USB", () -> select("",""),choice(s.device.isEmpty()));
        Set<String> seen = new HashSet<>();
        for (Routes.Endpoint e : Routes.available(this,"")) {
            if (e.key().isEmpty() || !seen.add(e.key())) continue;
            row(list,Shape.BT,e.name(),"Подключено",() -> select(e.key(),e.name()),choice(s.device.equals(e.key())));
        }
        for (HandsFree.Headset h : headsets) {
            if (h.key().isEmpty() || !seen.add(h.key())) continue;
            row(list,Shape.BT,h.name(),"Разговорный канал пока недоступен",
                    () -> select(h.key(),h.name()),choice(s.device.equals(h.key())));
        }
        if (!s.device.isEmpty() && !seen.contains(s.device))
            row(list,Shape.BT,s.deviceName,"Нет подключения",null,choice(true));
        note("Чтобы закрепить одно Bluetooth-устройство, подключите его и выберите здесь. Другие гарнитуры будут пропущены.",14);
        if (seen.isEmpty() && Routes.available(this,"").stream().anyMatch(e -> !e.wired()))
            note("Android скрыл адрес гарнитуры. Закрепить её отдельно пока нельзя.",12);
        if (!Access.bluetooth(this)) add(body,button("Разрешить доступ",Shape.BT,false,
                () -> request(Manifest.permission.BLUETOOTH_CONNECT)),20);
        row(group(20),Shape.BT,"Настройки Bluetooth",null,() -> system(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS));
        add(body,button("Проверить звук",Shape.PLAY,false,() -> go(Page.TEST)),20);
    }

    private void select(String key, String name) {
        if (!key.equals(s.device)) Announcements.cancel();
        Settings.prefs(this).edit().putString("device",key).putString("deviceName",name).apply();
        redraw(false);
    }

    private void unknown() {
        heading("Незнакомые номера",this::back,null);
        note("Пример для номера +7 962 123-57-57",18);
        LinearLayout list = group(14);
        String[] examples = {"+7, 962, 123, 57, 57", "57, 57", null, "Неизвестный, 57, 57", null};
        for (CallerText.Mode option : CallerText.Mode.values()) {
            row(list,null,option.label,examples[option.ordinal()],() -> {
                Settings.prefs(this).edit().putString("mode",option.name()).apply();
                redraw(false);
            },choice(option == s.mode));
        }
        note("Если номер скрыт и Android сообщил об этом, вы услышите «Номер скрыт».",16);
        if (s.repeat && s.mode != CallerText.Mode.QUIET)
            note("При втором звонке с того же незнакомого номера за 10 минут сначала прозвучит «Повторный звонок».",12);
        add(body,button("Проверить номер",Shape.PLAY,false,() -> { testMode=1; go(Page.TEST); }),20);
    }

    private void voice() {
        heading("Голос и громкость",this::back,null);
        row(group(12),Shape.SLIDERS,"Аудиопоток",s.stream.label,this::chooseStream);
        add(body,button(playing ? "Остановить" : "Послушать голос",playing ? Shape.STOP : Shape.PLAY,
                false,() -> preview("Лена. Саша. Виктор.",null,false)),12);
        note("Боковыми кнопками регулируйте громкость выбранного потока. Нажмите «Послушать голос» для проверки.",13);
        var clarity = toggle("На улице",s.clarity,false,on -> {
            stopTest();
            Settings.prefs(this).edit().putBoolean("clarity",on).apply();
            redraw(false);
        });
        row(group(12),Shape.VOICE,"На улице","Выделить согласные. Выключите для исходного звучания.",clarity::toggle,clarity);
        row(group(10),Shape.PULSE,"Отчёт о звуке","Открыть диагностику",() -> go(Page.DIAG));
        section("Русский голос");
        note("Используем русский голос телефона без интернета. Если он недоступен, пробуем Google, затем Елену.",14);
        LinearLayout controls = group(18);
        slider(controls,"Громкость","volume",s.volume,0,100);
        slider(controls,"Скорость","speed",s.speed,70,145);
        slider(controls,"Высота","pitch",s.pitch,70,130);
        if (s.hasPreviousVoice()) {
            row(group(12),Shape.VOICE,"Вернуть прежний темп и высоту",
                    "Скорость " + s.previousSpeed + " %  ·  Высота " + s.previousPitch + " %",() -> {
                stopTest();
                main.removeCallbacks(rebuildVoice);
                if (Settings.restorePreviousVoice(this)) NameJob.schedule(this,true);
                redraw(false);
            });
        }
        note("Ползунок меняет громкость речи внутри приложения. У гарнитуры может быть своя регулировка.",12);
        row(group(16),Shape.SLIDERS,"Вернуть исходные значения",null,() -> {
            stopTest();
            main.removeCallbacks(rebuildVoice);
            Settings.prefs(this).edit().remove("volume").remove("speed").remove("pitch").remove("male").remove("stream").remove("clarity").apply();
            NameJob.schedule(this,true); redraw(false);
        });
    }


    private void chooseStream() {
        stopTest();
        redraw(false);
        SpeechStream[] streams = SpeechStream.values();
        String[] labels = new String[streams.length];
        for (int i = 0; i < streams.length; i++) labels[i] = streams[i].label;
        new android.app.AlertDialog.Builder(this)
                .setTitle("Аудиопоток")
                .setSingleChoiceItems(labels, s.stream.ordinal(), (dialog, index) -> {
                    Settings.prefs(this).edit().putString("stream", streams[index].name()).apply();
                    dialog.dismiss();
                    redraw(false);
                })
                .setNegativeButton("Отмена", null).show();
    }

    private void slider(LinearLayout host,String title,String key,int initial,int min,int max) {
        if (host.getChildCount() != 0) divider(host,16);
        LinearLayout label = add(host,horizontal(),15);
        label.setPadding(dp(18),0,dp(18),0);
        label.addView(text(title,16,ink,580),grow());
        TextView value = text(initial + " %",16,accent,620);
        label.addView(value);
        SeekBar bar = new SeekBar(this);
        host.addView(bar,box(MATCH_PARENT,48));
        bar.setMin(min); bar.setMax(max); bar.setProgress(initial);
        bar.setContentDescription(title);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b,int v,boolean user) {
                value.setText(v + " %");
                if (user) {
                    Settings.prefs(MainActivity.this).edit().putInt(key,v).apply();
                    if (!key.equals("volume")) {
                        main.removeCallbacks(rebuildVoice);
                        main.postDelayed(rebuildVoice,600);
                    }
                }
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
    }

    private final Runnable rebuildVoice = () -> NameJob.schedule(this,true);

    private void test() {
        heading("Проверка звука",this::back,null);
        var routes = Routes.available(this,s.device);
        row(group(16),Shape.HEADSET,routes.isEmpty() ?
                        (waitingForSco() ? "Нет аудиоканала" : Routes.missing(s)) : availableHeadset(routes),
                routes.isEmpty() ? (waitingForSco() ? Routes.NO_CHANNEL : "Подключите наушники для проверки") : "Канал выбирается автоматически",
                () -> { if (!history.isEmpty() && history.peek()==Page.DEVICES) back(); else go(Page.DEVICES); });
        section("Что произнести");
        LinearLayout list = group(10);
        String[] cases = {"Имя контакта","Номер телефона","Номер скрыт"};
        for (int i=0; i<cases.length; i++) {
            int option = i;
            row(list,null,cases[i],null,() -> { stopTest(); testMode=option; redraw(false); },
                    choice(testMode==i));
        }
        if (testMode!=2) {
            EditText field = add(body,new EditText(this),16);
            field.setBackground(round(card,16));
            field.setPadding(dp(16),dp(15),dp(16),dp(15));
            field.setSingleLine(true);
            field.setTextSize(18);
            field.setTextColor(ink);
            field.setHintTextColor(muted);
            field.setHint(testMode == 0 ? "Введите имя" : "Введите номер");
            field.setInputType(testMode == 0 ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS :
                    InputType.TYPE_CLASS_PHONE);
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(testMode==0 ? 140 : 30)});
            field.setText(testMode == 0 ? testName : testNumber);
            field.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s,int a,int b,int c) {}
                public void onTextChanged(CharSequence v,int a,int b,int c) {
                    if (testMode==0) testName=v.toString(); else testNumber=v.toString();
                }
                public void afterTextChanged(android.text.Editable editable) {}
            });
            if (testMode == 0) {
                TextView pick = add(body,text("Выбрать из контактов",15,accent,620),2);
                pick.setGravity(Gravity.CENTER); pick.setMinHeight(dp(48)); action(pick,this::pickContact);
            } else note("Если номер записан в контактах, прозвучит имя. Иначе используется режим «" +
                    s.mode.label.replace("«","").replace("»","") + "».",12);
        }
        add(body,button(playing ? "Остановить" : "Воспроизвести",playing ? Shape.STOP : Shape.PLAY,
                false,() -> preview(testMode==0 ? testName.trim() : null,testMode==1 ? testNumber : null,
                        testMode==2)),16);
        note(s.voiceName() + "  ·  " + s.volume + " %  ·  " + delayLabel(s.delay),12);
        note("Отдельно проверьте настоящий входящий звонок. Во время вызова телефон может переключить звук.",12);
    }

    private void pickContact() {
        if (!Access.contacts(this)) { request(Manifest.permission.READ_CONTACTS); return; }
        Intent pick = new Intent(Intent.ACTION_PICK,ContactsContract.Contacts.CONTENT_URI);
        try { startActivityForResult(pick,20); }
        catch (android.content.ActivityNotFoundException e) { message("Введите имя в поле выше"); }
    }

    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if (code == Updates.PERMISSION) updates.afterPermission();
        if (code==20 && result==RESULT_OK && data!=null && data.getData()!=null &&
                ContactsContract.AUTHORITY.equals(data.getData().getAuthority())) {
            try (Cursor cursor = getContentResolver().query(data.getData(),
                    new String[]{ContactsContract.Contacts.DISPLAY_NAME_PRIMARY},null,null,null)) {
                if (cursor!=null && cursor.moveToFirst()) testName = cursor.getString(0);
            } catch (RuntimeException e) { message("Не удалось прочитать имя"); }
        }
        if (code==22) redraw(false);
    }

    private int previewId;
    private void stopTest() {
        previewId++;
        playing = false;
        Announcements.stopPreview();
    }

    private void preview(String name, String number, boolean hidden) {
        if (playing) { stopTest(); redraw(false); return; }
        if (!hidden && (name==null ? CallerText.digits(number).isEmpty() : name.isEmpty())) {
            message("Введите имя или номер"); return;
        }
        playing=true;
        int id = ++previewId;
        redraw(false);
        Announcements.preview(this,name,number,hidden,result -> {
            if (id!=previewId || isFinishing() || isDestroyed()) return;
            playing=false;
            redraw(false);
            if (result.startsWith("Отправлено")) NameJob.schedule(this,false);
            else message(result);
        });
    }

    private void permissions() {
        heading("Доступ к звонкам",this::back,null);
        note("Чтобы произносить имя или номер в гарнитуре, приложению нужны разрешения Android.",18);
        if (Access.ready(this)) {
            add(body,button("Готово",Shape.CHECK,false,this::back),16);
        } else {
            add(body,button("Разрешить по порядку",Shape.SHIELD,false,this::requestNext),18);
        }
        LinearLayout group = group(16);
        permission(group,Shape.PHONE,"Телефон","Начало и конец звонка",Manifest.permission.READ_PHONE_STATE);
        permission(group,Shape.CONTACTS,"Контакты","Поиск и подготовка имён",Manifest.permission.READ_CONTACTS);
        permission(group,Shape.BT,"Устройства поблизости","Подключение к гарнитуре",Manifest.permission.BLUETOOTH_CONNECT);
        section("Получение номера");
        note("Достаточно одного способа. С доступом к журналу Android передаёт номер при звонке. Саму историю приложение не читает.",8);
        LinearLayout number = group(14);
        permission(number,Shape.BOOK,"Журнал вызовов","Обычная звонилка сохраняется",Manifest.permission.READ_CALL_LOG);
        RoleManager roles = getSystemService(RoleManager.class);
        if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
            boolean held = Access.screening(this);
            row(number,Shape.SHIELD,"Определитель номера",held ? "Используется" :
                    "Альтернатива журналу вызовов",held ? null : this::role,held ? choice(true) : null);
            note("Если Android запретил доступ к журналу, можно выбрать определитель. Он заменит текущий антиспам и не получит скрытые номера.",12);
        }
        row(group(16),Shape.SETTINGS,"Настройки приложения","Если Android больше не спрашивает",this::appInfo);
        note("Имена читает синтезатор речи на телефоне. Интернет нужен для обновлений и отправки отчёта через GitHub.",14);
    }

    private void permission(LinearLayout group, Shape shape,String title,String hint,String permission) {
        boolean granted = Access.has(this,permission);
        row(group,shape,title,granted ? "Разрешено" : hint,granted ? null : () -> request(permission),
                granted ? choice(true) : null);
    }

    private void request(String permission) {
        if (getSharedPreferences("access",MODE_PRIVATE).getBoolean(permission,false)
                && !shouldShowRequestPermissionRationale(permission)) {
            appInfo(); return;
        }
        requestPermissions(new String[]{permission},11);
    }

    private void requestNext() {
        for (String p : new String[]{Manifest.permission.READ_PHONE_STATE,Manifest.permission.READ_CONTACTS,
                Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.READ_CALL_LOG}) {
            if (Access.has(this,p) || (p.equals(Manifest.permission.READ_CALL_LOG) && Access.screening(this)))
                continue;
            if (getSharedPreferences("access",MODE_PRIVATE).getBoolean(p,false)
                    && !shouldShowRequestPermissionRationale(p)) { appInfo(); return; }
            requestPermissions(new String[]{p},12);
            return;
        }
        if (Access.ready(this)) back();
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if (permissions.length==0 || results.length==0) return;
        boolean granted = results[0] == PackageManager.PERMISSION_GRANTED;
        getSharedPreferences("access",MODE_PRIVATE).edit().putBoolean(permissions[0],!granted).apply();
        NameJob.schedule(this,false);
        redraw(false);
        if (code==12 && granted) main.post(this::requestNext);
    }

    private void role() {
        new AlertDialog.Builder(this).setTitle("Сменить определитель номера?")
                .setMessage("Прежний определитель и его антиспам перестанут обрабатывать звонки. «Кто звонит?» пропускает все вызовы. Приложение «Телефон» останется прежним.")
                .setPositiveButton("Продолжить",(dialog,id) -> {
                    var roles = getSystemService(RoleManager.class);
                    try { startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING),22); }
                    catch (RuntimeException e) { message("Эта прошивка не поддерживает выбор определителя"); }
                }).setNegativeButton("Отмена",null).show();
    }

    private void message(String text) { Toast.makeText(this,text,Toast.LENGTH_LONG).show(); }
    private void appInfo() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException unavailable) { message("Откройте настройки приложения вручную"); }
    }
    private void system(String screen) {
        try { startActivity(new Intent(screen)); } catch (RuntimeException e) { appInfo(); }
    }

    private String backgroundState() {
        try {
            if (getSystemService(android.app.ActivityManager.class).isBackgroundRestricted())
                return "Ограничена системой";
            if (getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()))
                return "Без оптимизации батареи";
            return "Обычная оптимизация Android";
        } catch (IllegalArgumentException | SecurityException unavailable) {
            // The uid-to-package mapping can disappear during replacement or uninstallation.
            return "Проверьте ограничения в настройках телефона";
        }
    }

    private void diagnostics() {
        heading("Диагностика",this::back,null);
        section("Отчёт о звуке");
        note("Последние 8 проверок и звонков. Только технические данные, модель телефона и время. Без имён контактов, номеров и записи речи.",13);
        LinearLayout reports = group(12);
        row(reports,Shape.PULSE,"Создать Issue на GitHub","Две последние попытки · публичный отчёт",() -> {
            if (Diagnostics.state(this).getString("audioReports","").isEmpty()) {
                message("Сначала проверьте голос или дождитесь звонка");
                return;
            }
            Uri url = AudioReport.issue(this);
            new android.app.AlertDialog.Builder(this).setTitle("Открыть GitHub?")
                    .setMessage("GitHub получит модель телефона, версию Android, время и данные о звуке двух последних попыток. После публикации отчёт увидят все. Добавьте, как было слышно, и нажмите Create.")
                    .setNegativeButton("Отмена",null)
                    .setPositiveButton("Открыть", (dialog, which) -> {
                        try { startActivity(new Intent(Intent.ACTION_VIEW,url)); }
                        catch (RuntimeException unavailable) { message("Откройте браузер или скопируйте отчёт вручную"); }
                    }).show();
        });
        row(reports,Shape.BOOK,"Скопировать отчёт о звуке","Все 8 последних попыток",() -> {
            if (Diagnostics.state(this).getString("audioReports","").isEmpty()) {
                message("Сначала нажмите «Послушать голос» или дождитесь звонка");
                return;
            }
            var clipboard = getSystemService(android.content.ClipboardManager.class);
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Отчёт о звуке",AudioReport.read(this)));
            message("Отчёт скопирован");
        });
        row(reports,Shape.PULSE,"Показать отчёт",null,() -> {
            TextView detail = new TextView(this);
            detail.setTextSize(15);
            detail.setTextIsSelectable(true);
            detail.setPadding(dp(20),dp(12),dp(20),dp(12));
            detail.setText(AudioReport.read(this));
            var panel = new android.widget.ScrollView(this);
            panel.addView(detail);
            new android.app.AlertDialog.Builder(this).setTitle("Отчёт о звуке").setView(panel)
                    .setPositiveButton("Закрыть",null).show();
        });
        var state = Diagnostics.state(this);
        var routes = Routes.available(this,s.device);
        long last = state.getLong("lastRing",0);
        section("Работа в фоне");
        LinearLayout status = group(10);
        row(status,Shape.SHIELD,"Разрешения",Access.ready(this) ? "Всё настроено" : "Нужна настройка",() -> go(Page.ACCESS));
        row(status,Shape.HEADSET,"Доступная гарнитура",routes.isEmpty() ? (waitingForSco() ? Routes.NO_CHANNEL : Routes.missing(s)) :
                availableHeadset(routes),() -> go(Page.DEVICES));
        row(status,Shape.PHONE,"Последний входящий",last == 0 ? "Звонков пока не было" :
                new java.text.SimpleDateFormat("dd.MM.yyyy, HH:mm:ss",Locale.ROOT).format(new java.util.Date(last)),null);
        row(status,Shape.PULSE,"Фоновая работа",backgroundState(),this::appInfo);
        note("Если звонок с погашенным экраном не попал в журнал, в настройках батареи ColorOS разрешите фоновую работу и автозапуск.",12);
        section("Готовые имена");
        LinearLayout cache = group(10);
        debugCache = add(cache,text("",15,muted,470),0);
        debugCache.setPadding(dp(16),dp(15),dp(16),dp(15));
        updateCacheText();
        row(cache,Shape.CACHE,"Обновить имена","Подготовить все имена из контактов",() -> {
            if (!Access.contacts(this)) { go(Page.ACCESS); return; }
            if (!s.enabled) { message("Сначала включите озвучивание"); return; }
            NameJob.schedule(this,true);
            updateCacheText();
        });
        row(cache,Shape.BOOK,"Очистить кэш имён",null,() -> {
            NameJob.clear(this);
            updateCacheText();
        });
        section("Последние события");
        LinearLayout events = group(10);
        String log = state.getString("events","");
        TextView list = add(events,text(log.isEmpty() ? "Событий пока нет" : log,14,ink,440),0);
        list.setLineSpacing(dp(4),1.16f);
        list.setPadding(dp(16),dp(16),dp(16),dp(16));
        if (!log.isEmpty()) row(events,Shape.BOOK,"Очистить журнал",null,() -> {
            state.edit().remove("events").remove("audioReports").remove("lastRing").apply();
            Privacy.clearHistory(this);
            redraw(false);
        });
        note("Здесь остаются только время и результат. В журнале нет имён и номеров.",12);
        LinearLayout app = group(18);
        row(app,Shape.REPEAT,"Проверить обновления","Установлена версия " + BuildConfig.VERSION_NAME,updates::manual);
        row(app,Shape.INFO,"Кто звонит?","RHVoice  ·  Лицензии",this::credits);
    }

    private void updateCacheText() {
        if (debugCache==null) return;
        String note = Diagnostics.state(this).getString("cache","Имена пока не подготовлены");
        TextView label = debugCache;
        label.setText(note);
        new Thread(() -> {
            double size = NameAudio.size(getApplicationContext())/1048576.0;
            String detail = String.format(Locale.forLanguageTag("ru"),"Занято %.2f МБ",size);
            main.post(() -> {
                if (resumed && debugCache == label && note.contentEquals(label.getText()))
                    label.setText(note + "\n" + detail);
            });
        }, "cache-size").start();
        main.removeCallbacks(cachePoll);
        if (note.startsWith("Очищаю") || NameJob.pending(this))
            main.postDelayed(cachePoll,2500);
    }
    private final Runnable cachePoll = this::updateCacheText;

    private void credits() {
        try (var input = getAssets().open("LICENSE.txt")) {
            var bytes = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = input.read(buf)) != -1) bytes.write(buf,0,n);
            String license = bytes.toString("UTF-8");
            new AlertDialog.Builder(this).setTitle("О приложении")
                    .setMessage("Кто звонит?  ·  DUXANATOR\nРусская речь — RHVoice, Ольга Яковлева и участники проекта. Запасной голос Елена.\n\nИсходный код и лицензии\ngithub.com/DUXANATOR/who-calls-android\n\n" + license)
                    .setPositiveButton("Закрыть",null).show();
        } catch (IOException e) { message("Лицензии доступны в репозитории"); }
    }
}
