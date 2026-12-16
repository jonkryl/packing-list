package com.jonkryl.packinglist;

import android.app.AlertDialog;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.*;
import com.jonkryl.packinglist.ads.BannerController;
import com.jonkryl.packinglist.domain.*;
import com.jonkryl.packinglist.domain.PackingModels.*;
import java.time.LocalDate;
import java.util.*;

/** All product state is persisted by the repository before a new UI state is shown. */
public final class MainActivity extends ComponentActivity {
    private static final int INK=0xff193a38, TEAL=0xff176b5a, MUTED=0xff526b67, PAPER=0xfff4f6f1;
    private static final String FIRST_PACKING_DAY = "first_packing_day";
    private static final String PACKED_ON_LATER_DAY = "packed_on_later_day";
    private static final String BANNER_UNLOCKED = "home_banner_unlocked";
    private PackingRepository repository;
    private PackingState packingState;
    private long tripId=-1;
    private boolean remaining=false;
    private Grouping grouping=Grouping.NONE;
    private String query="";
    private final Set<String> collapsedGroups = new HashSet<>();
    private RecyclerView list;
    private Rows adapter;
    private LinearLayout root, undoBar;
    private FrameLayout windowHost;
    private LinearLayout tripPane;
    private RecyclerView tripNavigation;
    private TripNavigation navigationAdapter;
    private boolean expanded;
    private long restoredRow=Long.MIN_VALUE;
    private int restoredOffset;
    private AlertDialog editor;
    private String editorKind;
    private long editorId=-1;
    private Bundle restoredEditor;
    private TextView title;
    private Button action, back;
    private BannerController banner;
    private PlayReviewPrompt reviewPrompt;
    private SharedPreferences packingProgress;
    private boolean suppressBannerOnHomeVisit;
    private PackingRepository.UndoToken undo;
    private boolean english;
    private OnBackPressedCallback tripBack;

    @Override protected void attachBaseContext(Context base) {
        String language=base.getSharedPreferences("app_settings",Context.MODE_PRIVATE).getString("language","system");
        if("ru".equals(language)||"en".equals(language)){
            Configuration configuration=new Configuration(base.getResources().getConfiguration());
            configuration.setLocales(new LocaleList(Locale.forLanguageTag(language)));
            base=base.createConfigurationContext(configuration);
        }
        super.attachBaseContext(base);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        english=!getResources().getConfiguration().getLocales().get(0).getLanguage().equals("ru");
        packingState=new ViewModelProvider(this,new PackingState.Factory(getApplication())).get(PackingState.class);
        repository=packingState.repository;
        packingProgress=getSharedPreferences("packing_progress", MODE_PRIVATE);
        restoreHomeBannerEligibility();
        reviewPrompt=new PlayReviewPrompt(this);
        suppressBannerOnHomeVisit=state!=null && state.getBoolean("suppress_home_banner");
        if(state!=null){
            tripId=state.getLong("trip",-1); remaining=state.getBoolean("remaining"); grouping=Grouping.valueOf(state.getString("group","NONE")); query=state.getString("query",""); restoredRow=state.getLong("anchor_id",Long.MIN_VALUE);restoredOffset=state.getInt("anchor_offset");restoredEditor=state.getBundle("editor");
            ArrayList<String> savedGroups = state.getStringArrayList("collapsed_groups");
            if (savedGroups != null) collapsedGroups.addAll(savedGroups);
        }
        else tripId=getPreferences(0).getLong("trip",-1);
        tripBack=new OnBackPressedCallback(tripId>=0){
            @Override public void handleOnBackPressed(){goHome();}
        };
        getOnBackPressedDispatcher().addCallback(this,tripBack);
        windowHost=new FrameLayout(this);windowHost.setBackgroundColor(PAPER);
        ViewCompat.setOnApplyWindowInsetsListener(windowHost,(v,insets)->{androidx.core.graphics.Insets s=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());androidx.core.graphics.Insets ime=insets.getInsets(WindowInsetsCompat.Type.ime());v.setPadding(s.left,s.top,s.right,Math.max(s.bottom,ime.bottom));return insets;});
        root=new Workspace();root.setId(R.id.workspace);
        windowHost.addView(root,new FrameLayout.LayoutParams(-1,-1,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        LinearLayout bar=row(); bar.setPadding(dp(12),dp(6),dp(12),dp(6));
        back=button("‹",v->goHome()); back.setContentDescription(t("Все поездки","All trips")); bar.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));
        title=text(t("Собрано","Packed"),22,true); bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        Button menu=button("⋮",this::appMenu); menu.setContentDescription(t("Меню","Menu"));bar.addView(menu,new LinearLayout.LayoutParams(dp(48),dp(48)));root.addView(bar);
        LinearLayout body=row();root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        tripPane=column();tripPane.setId(R.id.trip_pane);tripPane.setPadding(dp(16),dp(8),dp(8),dp(8));tripPane.setVisibility(View.GONE);
        tripPane.addView(text(t("Поездки","Trips"),22,true));
        tripNavigation=new RecyclerView(this);tripNavigation.setId(R.id.trip_navigation);tripNavigation.setLayoutManager(new LinearLayoutManager(this));tripNavigation.setItemAnimator(null);
        navigationAdapter=new TripNavigation();tripNavigation.setAdapter(navigationAdapter);tripPane.addView(tripNavigation,new LinearLayout.LayoutParams(-1,0,1));
        Button newTrip=button(t("＋ Новая поездка","＋ New trip"),v->tripEditor(null));newTrip.setId(R.id.new_trip_button);tripPane.addView(newTrip,new LinearLayout.LayoutParams(-1,-2));
        body.addView(tripPane,new LinearLayout.LayoutParams(dp(280),-1));
        LinearLayout detail=column();detail.setId(R.id.detail_pane);body.addView(detail,new LinearLayout.LayoutParams(0,-1,1));
        list=new RecyclerView(this); list.setId(R.id.main_list);list.setLayoutManager(new LinearLayoutManager(this));list.setItemAnimator(null);
        adapter=new Rows(); list.setAdapter(adapter);detail.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        undoBar=row();undoBar.setPadding(dp(12),0,dp(12),0);undoBar.setBackgroundColor(0xffdcebe3);detail.addView(undoBar);undoBar.setVisibility(View.GONE);
        action=button("",v->{if(tripId<0)tripEditor(null);else itemEditor(null);}); action.setId(R.id.add_button);action.setTextColor(Color.WHITE);action.setBackground(round(TEAL,16));
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,-2);ap.setMargins(dp(16),dp(8),dp(16),dp(12));detail.addView(action,ap);
        FrameLayout ad=new FrameLayout(this);ad.setId(R.id.ad_container);root.addView(ad,new LinearLayout.LayoutParams(-1,-2));
        setContentView(windowHost);banner=new BannerController(this);banner.attach(ad);refresh(false);
        if(packingState.undo!=null)offerUndo(packingState.undo);
        list.post(()->{restoreAnchor();restoreEditor();});
    }
    @Override protected void onStart(){super.onStart();if(banner!=null)banner.onStart();}
    @Override protected void onStop(){if(banner!=null)banner.onStop();super.onStop();}
    @Override protected void onDestroy(){if(editor!=null)editor.dismiss();if(banner!=null)banner.destroy();super.onDestroy();}
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);
        b.putStringArrayList("collapsed_groups", new ArrayList<>(collapsedGroups));
        b.putBoolean("suppress_home_banner",suppressBannerOnHomeVisit);b.putLong("trip",tripId);b.putBoolean("remaining",remaining);b.putString("group",grouping.name());b.putString("query",query);LinearLayoutManager lm=(LinearLayoutManager)list.getLayoutManager();int first=lm.findFirstVisibleItemPosition();if(first>=0&&first<adapter.data.size()){View anchor=lm.findViewByPosition(first);b.putLong("anchor_id",adapter.data.get(first).id);b.putInt("anchor_offset",anchor==null?0:anchor.getTop()-list.getPaddingTop());}if(editor!=null&&editor.isShowing()&&editorKind!=null){Bundle draft=new Bundle();draft.putString("kind",editorKind);draft.putLong("id",editorId);draft.putBundle("window",editor.onSaveInstanceState());b.putBundle("editor",draft);}
    }
    private String t(String ru,String en){return english?en:ru;}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(this);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private GradientDrawable round(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView text(String s,int size,boolean bold){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(INK);if(bold)v.setTypeface(null,Typeface.BOLD);v.setIncludeFontPadding(true);return v;}
    private Button button(String s,View.OnClickListener click){Button b=new Button(this);b.setStateListAnimator(null);b.setElevation(0f);b.setTranslationZ(0f);b.setText(s);b.setTextSize(16);b.setAllCaps(false);b.setMaxLines(Integer.MAX_VALUE);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setTextColor(TEAL);b.setOnClickListener(click);return b;}
    private void restoreAnchor(){if(restoredRow==Long.MIN_VALUE)return;int position=rowIndex(restoredRow);if(position>=0)((LinearLayoutManager)list.getLayoutManager()).scrollToPositionWithOffset(position,restoredOffset);restoredRow=Long.MIN_VALUE;}
    private final class Workspace extends LinearLayout {
        Workspace(){super(MainActivity.this);setOrientation(VERTICAL);}
        @Override protected void onMeasure(int widthSpec,int heightSpec){int available=MeasureSpec.getSize(widthSpec);boolean wide=available>=dp(840);if(wide!=expanded){expanded=wide;if(tripPane!=null)tripPane.setVisibility(wide?View.VISIBLE:View.GONE);}super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(available,dp(wide?1200:720)),MeasureSpec.EXACTLY),heightSpec);}
    }
    private void resetTripFilters(){remaining=false;grouping=Grouping.NONE;query="";collapsedGroups.clear();}
    private void goHome() {
        Trip previousTrip = repository.getTrip(tripId);
        tripId = -1;
        resetTripFilters();
        restoreHomeBannerEligibility();
        suppressBannerOnHomeVisit = previousTrip != null && meaningfulProgress(previousTrip)
                && packingProgress.getBoolean(PACKED_ON_LATER_DAY, false)
                && reviewPrompt.maybeLaunch(() -> tripId < 0 && editor == null
                        && getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED));
        refresh(false);
    }

    private static boolean meaningfulProgress(Trip trip) {
        int packed = trip.packedCount();
        return packed >= 3 || (packed > 0 && packed == trip.itemCount());
    }

    private void restoreHomeBannerEligibility() {
        if (packingProgress.getBoolean(BANNER_UNLOCKED, false)) return;
        if (packingProgress.contains(FIRST_PACKING_DAY)
                || repository.listTrips().stream().anyMatch(trip -> trip.packedCount() > 0)) {
            packingProgress.edit().putBoolean(BANNER_UNLOCKED, true).apply();
        }
    }

    private void changePackedMark(Item item, boolean packed) {
        PackingRepository.UndoToken change = repository.setPacked(tripId, item.id, packed);
        if (packed && !item.packed) {
            SharedPreferences.Editor progress = packingProgress.edit().putBoolean(BANNER_UNLOCKED, true);
            long today = LocalDate.now().toEpochDay();
            if (!packingProgress.contains(FIRST_PACKING_DAY)) {
                progress.putLong(FIRST_PACKING_DAY, today);
            } else if (today > packingProgress.getLong(FIRST_PACKING_DAY, today)
                    && !packingProgress.getBoolean(PACKED_ON_LATER_DAY, false)) {
                progress.putBoolean(PACKED_ON_LATER_DAY, true);
            }
            progress.apply();
        }
        offerUndo(change);
        refresh(true);
    }
    private void openTrip(long id){tripId=id;resetTripFilters();refresh(false);}
    private void refresh(boolean keepScroll){
        LinearLayoutManager layout=(LinearLayoutManager)list.getLayoutManager();
        int oldFirst=keepScroll?layout.findFirstVisibleItemPosition():-1; int offset=0;ArrayList<Long> oldIds=new ArrayList<>();
        if(oldFirst>=0){View anchor=layout.findViewByPosition(oldFirst);if(anchor!=null)offset=anchor.getTop()-list.getPaddingTop();for(Entry e:adapter.data)oldIds.add(e.id);}
        Trip trip=tripId>=0?repository.getTrip(tripId):null;if(tripId>=0&&trip==null){tripId=-1;resetTripFilters();}
        tripBack.setEnabled(tripId>=0);
        getPreferences(0).edit().putLong("trip",tripId).apply();
        title.setText(t("Собрано","Packed")); back.setVisibility(tripId>=0?View.VISIBLE:View.GONE);
        action.setText(tripId<0?t("＋ Новая поездка","＋ New trip"):t("＋ Добавить вещь","＋ Add item"));
        adapter.data.clear();
        if (tripId < 0) {
            adapter.data.add(new Entry(-1,"intro",null));
            for (Trip existing : repository.listTrips()) adapter.data.add(new Entry(existing.id,"trip",existing));
            if (repository.listTrips().isEmpty()) adapter.data.add(new Entry(-2,"starter_templates",null));
        }
        else {
            adapter.data.add(new Entry(-1, "hero", trip));
            adapter.data.add(new Entry(-2, "filters", trip));
            fillTripItems(trip);
        }
        adapter.notifyDataSetChanged();
        navigationAdapter.notifyDataSetChanged();
        int target=-1;if(oldFirst>=0){for(int j=oldFirst;j<oldIds.size()&&target<0;j++)target=rowIndex(oldIds.get(j));for(int j=oldFirst-1;j>=0&&target<0;j--)target=rowIndex(oldIds.get(j));}
        if(target>=0)layout.scrollToPositionWithOffset(target,offset);else list.scrollToPosition(0);
        banner.setPlacementEnabled(tripId < 0 && !repository.listTrips().isEmpty()
                && !suppressBannerOnHomeVisit && packingProgress.getBoolean(BANNER_UNLOCKED, false));
    }

    private void fillTripItems(Trip trip) {
        int first = adapter.data.size();
        if (grouping == Grouping.NONE) {
            for (Item item : PackingLogic.visibleItems(trip, remaining, grouping, query)) {
                adapter.data.add(new Entry(item.id, "item", item));
            }
        } else {
            for (PackingGroupView.Summary summary : PackingGroupView.summarize(trip, remaining, grouping, english, query)) {
                ItemGroup group = summary.group();
                if (!summary.complete()) collapsedGroups.remove(groupKey(group));
                adapter.data.add(new Entry(-100000 - (group.ownerId == null ? 0 : group.ownerId), "group", summary));
                if (!isCollapsed(summary)) {
                    for (Item item : group.items) adapter.data.add(new Entry(item.id, "item", item));
                }
            }
        }
        if (adapter.data.size() == first) adapter.data.add(new Entry(-3, "empty", emptyMessage(trip)));
    }

    private String groupKey(ItemGroup group) {
        return grouping.name() + ":" + group.ownerId;
    }

    private boolean mayCollapse(PackingGroupView.Summary summary) {
        return summary.complete() && !remaining && query.trim().isEmpty();
    }

    private boolean isCollapsed(PackingGroupView.Summary summary) {
        return mayCollapse(summary) && collapsedGroups.contains(groupKey(summary.group()));
    }

    private void showGroupHeader(LinearLayout box, PackingGroupView.Summary summary) {
        ItemGroup group = summary.group();
        LinearLayout row = row();
        TextView heading = text(group.label, 18, true);
        heading.setTextColor(TEAL);
        ViewCompat.setAccessibilityHeading(heading, true);
        row.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        if (mayCollapse(summary)) {
            boolean collapsed = isCollapsed(summary);
            String label = collapsed ? t("Развернуть", "Expand") : t("Свернуть", "Collapse");
            Button toggle = button(label, view -> {
                String key = groupKey(group);
                if (collapsed) collapsedGroups.remove(key);
                else collapsedGroups.add(key);
                refresh(true);
            });
            toggle.setContentDescription(label + " · " + group.label);
            row.addView(toggle, new LinearLayout.LayoutParams(-2, -2));
        }
        box.addView(row);
        String counts = summary.total() == 0 ? t("Пока нет вещей", "No items yet")
                : String.format(getResources().getConfiguration().getLocales().get(0),
                    t("Собрано %1$d из %2$d · Осталось %3$d", "Packed %1$d of %2$d · %3$d remaining"),
                    summary.packed(), summary.total(), summary.remaining());
        TextView progress = text(counts, 14, false);
        progress.setTextColor(MUTED);
        box.addView(progress);
    }
    private int rowIndex(long id){for(int i=0;i<adapter.data.size();i++)if(adapter.data.get(i).id==id)return i;return -1;}
    private void safe(Runnable operation){try{operation.run();}catch(RuntimeException e){refresh(true);new AlertDialog.Builder(this).setTitle(t("Изменение не сохранено","Change was not saved")).setMessage(e instanceof IllegalArgumentException?e.getMessage():t("Не удалось сохранить данные. Освободите место и повторите. Предыдущие данные сохранены.","Could not save. Free some storage and try again. Previous data is preserved.")).setPositiveButton("OK",null).show();}}
    private void offerUndo(PackingRepository.UndoToken token){undo=token;packingState.undo=token;undoBar.removeAllViews();TextView label=text(t("Изменение сохранено","Change saved"),14,false);undoBar.addView(label,new LinearLayout.LayoutParams(0,-2,1));Button b=button(t("Отменить","Undo"),v->safe(()->{if(repository.undo(undo)){undo=null;packingState.undo=null;undoBar.setVisibility(View.GONE);refresh(true);}}));b.setId(R.id.undo_button);undoBar.addView(b);undoBar.setVisibility(View.VISIBLE);}
    private void appMenu(View anchor){PopupMenu p=new PopupMenu(this,anchor);p.getMenu().add(t("Язык","Language")).setOnMenuItemClickListener(m->{languageChoice();return true;});p.getMenu().add(t("Приватность рекламы","Ad privacy")).setOnMenuItemClickListener(m->{banner.showPrivacyChoice();return true;});p.getMenu().add(t("Политика конфиденциальности","Privacy policy")).setOnMenuItemClickListener(m->{banner.openPrivacyPolicy();return true;});p.show();}
    private void languageChoice(){
        SharedPreferences preferences=getSharedPreferences("app_settings",Context.MODE_PRIVATE);
        String language=preferences.getString("language","system");
        String[] values={"system","ru","en"};int selected="ru".equals(language)?1:"en".equals(language)?2:0;
        new AlertDialog.Builder(this).setTitle(t("Язык","Language"))
                .setSingleChoiceItems(new String[]{t("Как в системе","System default"),"Русский","English"},selected,(dialog,index)->{
                    preferences.edit().putString("language",values[index]).apply();
                    dialog.dismiss();recreate();
                }).setNegativeButton(t("Отмена","Cancel"),null).show();
    }
    private void tripMenu(Trip trip, View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(t("Изменить поездку", "Edit trip")).setOnMenuItemClickListener(item -> { tripEditor(trip); return true; });
        menu.getMenu().add(t("Участники и сумки", "People and bags")).setOnMenuItemClickListener(item -> { manageOwners(trip); return true; });
        menu.getMenu().add(t("Копировать поездку", "Copy trip")).setOnMenuItemClickListener(item -> { copyDialog(trip); return true; });
        menu.getMenu().add(t("Вставить список вещей", "Paste packing list")).setOnMenuItemClickListener(item -> { pasteItems(trip); return true; });
        menu.getMenu().add(t("Поделиться списком", "Share list")).setOnMenuItemClickListener(item -> { shareTrip(trip); return true; });
        if (trip.items.stream().anyMatch(item -> item.packed) && trip.items.stream().anyMatch(item -> !item.packed)) {
            menu.getMenu().add(t("Поделиться несобранным", "Share unpacked items")).setOnMenuItemClickListener(item -> {
                sendTrip(trip, true);
                return true;
            });
        }
        menu.getMenu().add(t("Удалить поездку", "Delete trip")).setOnMenuItemClickListener(item -> {
            new AlertDialog.Builder(this).setTitle(t("Удалить поездку?", "Delete trip?"))
                    .setMessage(trip.title).setNegativeButton(t("Оставить", "Keep"), null)
                    .setPositiveButton(t("Удалить", "Delete"), (dialog, button) -> safe(() -> {
                        offerUndo(repository.deleteTrip(trip.id));
                        refresh(true);
                    })).show();
            return true;
        });
        menu.show();
    }

    public void shareTrip(Trip trip) {
        sendTrip(trip, false);
    }

    private void sendTrip(Trip trip, boolean unpackedOnly) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, trip.title);
        send.putExtra(Intent.EXTRA_TEXT, unpackedOnly
                ? repository.exportUnpacked(trip.id, english) : repository.exportTrip(trip.id, english));
        startActivity(Intent.createChooser(send, t("Поделиться списком", "Share packing list")));
    }
    private EditText field(LinearLayout box,String label,String value,int id,int type){TextView l=text(label,14,true);box.addView(l);EditText e=new EditText(this);e.setId(id);e.setText(value);e.setTextSize(18);e.setInputType(type);e.setSingleLine(true);e.setMinHeight(dp(48));e.setTextColor(INK);box.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
    private LinearLayout form(){LinearLayout b=column();b.setPadding(dp(20),dp(8),dp(20),dp(12));return b;}
    private final class FormDialog extends AlertDialog {
        FormDialog(String heading,View content){super(MainActivity.this);setTitle(heading);setView(content);setButton(BUTTON_NEGATIVE,t("Отмена","Cancel"),(DialogInterface.OnClickListener)null);setButton(BUTTON_POSITIVE,t("Сохранить","Save"),(DialogInterface.OnClickListener)null);}
        @Override public void show(){super.show();fitDialog(this);}
    }
    private void fitDialog(AlertDialog dialog){Window window=dialog.getWindow();if(window==null)return;window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);int width=windowHost.getWidth()-windowHost.getPaddingLeft()-windowHost.getPaddingRight();if(width>=dp(600))window.setLayout(Math.min(dp(560),width-dp(48)),WindowManager.LayoutParams.WRAP_CONTENT);for(int id:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){Button button=dialog.getButton(id);if(button!=null){button.setMinHeight(dp(48));button.setMaxLines(Integer.MAX_VALUE);}}}
    private AlertDialog dialog(String heading,LinearLayout box){ScrollView scroll=new ScrollView(this);scroll.setId(R.id.editor_scroll);scroll.addView(box);return new FormDialog(heading,scroll);}
    private void trackEditor(AlertDialog dialog,String kind,long id){editor=dialog;editorKind=kind;editorId=id;dialog.setOnDismissListener(ignored->{if(editor==dialog){editor=null;editorKind=null;}});}
    private void restoreEditor(){Bundle draft=restoredEditor;restoredEditor=null;if(draft==null)return;String kind=draft.getString("kind","");long id=draft.getLong("id",-1);Trip trip=repository.getTrip(tripId);if(kind.equals("trip")){Trip selected=id<0?null:repository.getTrip(id);if(id>=0&&selected==null)return;tripEditor(selected);}else if(kind.equals("weekend")&&tripId<0)showWeekendConfirmation();else if(kind.equals("search")&&trip!=null)searchItems();else if(kind.equals("item")&&trip!=null){Item selected=null;if(id>=0){for(Item value:trip.items)if(value.id==id)selected=value;if(selected==null)return;}itemEditor(selected);}else if(kind.equals("copy")&&repository.getTrip(id)!=null)copyDialog(repository.getTrip(id));else if(kind.equals("paste")&&repository.getTrip(id)!=null)pasteItems(repository.getTrip(id));else return;Bundle state=draft.getBundle("window");if(editor!=null&&state!=null)editor.onRestoreInstanceState(state);}
    private void pasteItems(Trip trip) {
        LinearLayout body = form();
        EditText input = field(body, t("Одна вещь на строку", "One item per line"), "",
                R.id.pasted_items, InputType.TYPE_CLASS_TEXT);
        input.setSingleLine(false);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(4);
        input.setMaxLines(8);
        input.setHint(t("Паспорт\nЗарядка\nАптечка", "Passport\nCharger\nFirst aid kit"));
        AlertDialog pasteDialog = dialog(t("Вставить список вещей", "Paste packing list"), body);
        trackEditor(pasteDialog, "paste", trip.id);
        pasteDialog.setOnShowListener(ignored -> {
            Button add = pasteDialog.getButton(AlertDialog.BUTTON_POSITIVE);
            add.setText(t("Добавить вещи", "Add items"));
            add.setOnClickListener(view -> {
                String raw = input.getText().toString();
                if (raw.length() > 40000) {
                    input.setError(t("Вставьте не более 200 вещей за раз", "Paste up to 200 items at once"));
                    return;
                }
                List<String> names = new ArrayList<>();
                for (String line : raw.split("\\r\\n|\\r|\\n")) {
                    String name = line.trim();
                    if (name.isEmpty()) continue;
                    if (name.length() > 160) {
                        input.setError(t("Сократите названия до 160 символов", "Keep item names within 160 characters"));
                        return;
                    }
                    names.add(name);
                }
                if (names.isEmpty() || names.size() > 200) {
                    input.setError(t("Введите от 1 до 200 вещей", "Enter 1 to 200 items"));
                    return;
                }
                safe(() -> {
                    offerUndo(repository.addItems(trip.id, names));
                    pasteDialog.dismiss();
                    if (tripId == trip.id) refresh(true);
                    else openTrip(trip.id);
                });
            });
        });
        pasteDialog.show();
    }

    private String templateName(Template template) {
        switch (template) {
            case WEEKEND: return t("Выходные", "Weekend");
            case BUSINESS: return t("Рабочая поездка", "Business trip");
            case WITH_KIDS: return t("С детьми", "With kids");
            default: return t("Пустой список", "Empty list");
        }
    }

    private void showStarterTemplates(LinearLayout box) {
        box.addView(text(t("Начните с шаблона", "Start from a template"), 19, true));
        for (Template template : Template.values()) {
            if (template == Template.EMPTY) continue;
            Button entry = button(templateName(template), view -> {
                if (template == Template.WEEKEND) showWeekendConfirmation();
                else tripEditor(null, template);
            });
            entry.setBackground(round(Color.WHITE, 14));
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
            layout.topMargin = dp(8);
            box.addView(entry, layout);
        }
    }

    private void showWeekendConfirmation() {
        String name = templateName(Template.WEEKEND);
        AlertDialog confirm = new AlertDialog.Builder(this)
                .setTitle(name)
                .setMessage(t("Создайте список вещей на выходные. Даты и название можно изменить в поездке.",
                        "Start with a weekend packing list. You can edit the dates and name in the trip."))
                .setNegativeButton(t("Отмена", "Cancel"), null)
                .setPositiveButton(t("Создать список", "Create list"), null)
                .create();
        trackEditor(confirm, "weekend", -1);
        confirm.setOnShowListener(dialog -> confirm.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> safe(() -> {
                    createAndOpenTrip(name, "", "", Template.WEEKEND);
                    confirm.dismiss();
                })));
        confirm.show();
    }

    private void createAndOpenTrip(String name, String start, String end, Template template) {
        openTrip(repository.createTrip(name, start, end, template, english));
    }

    private void tripEditor(Trip trip) {
        tripEditor(trip, Template.EMPTY);
    }

    private void tripEditor(Trip trip, Template initialTemplate) {
        LinearLayout b = form();
        String initialName = trip != null ? trip.title : initialTemplate == Template.EMPTY ? "" : templateName(initialTemplate);
        EditText name = field(b,t("Название поездки","Trip name"),initialName,R.id.trip_name,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        EditText start=field(b,t("Начало · ГГГГ-ММ-ДД (необязательно)","Start · YYYY-MM-DD (optional)"),trip==null?"":trip.startDate,R.id.start_date,InputType.TYPE_CLASS_DATETIME);EditText end=field(b,t("Конец · ГГГГ-ММ-ДД (необязательно)","End · YYYY-MM-DD (optional)"),trip==null?"":trip.endDate,R.id.end_date,InputType.TYPE_CLASS_DATETIME);
        Spinner templates = new Spinner(this);
        if (trip == null) {
            b.addView(text(t("Стартовый список","Start with"),14,true));
            templates.setId(R.id.template_spinner);
            List<String> templateNames = new ArrayList<>();
            for (Template template : Template.values()) templateNames.add(templateName(template));
            templates.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,templateNames));
            templates.setSelection(initialTemplate.ordinal());
            templates.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                private String suggested = initialName;

                @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    Template selected = Template.values()[position];
                    String next = selected == Template.EMPTY ? "" : templateName(selected);
                    String current = name.getText().toString();
                    if ((current.trim().isEmpty() || current.equals(suggested)) && !current.equals(next)) {
                        name.setText(next);
                    }
                    suggested = next;
                }

                @Override public void onNothingSelected(AdapterView<?> parent) {}
            });
            b.addView(templates,new LinearLayout.LayoutParams(-1,dp(56)));
            b.addView(text(t("Все вещи, участники и сумки можно менять.","All items, people and bags can be changed."),14,false));
        }
        AlertDialog d = dialog(trip == null ? t("Новая поездка", "New trip") : t("Изменить поездку", "Edit trip"), b);
        trackEditor(d, "trip", trip == null ? -1 : trip.id);
        d.setOnShowListener(window -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> safe(() -> {
            Template selected = trip == null ? Template.values()[templates.getSelectedItemPosition()] : Template.EMPTY;
            String n = name.getText().toString().trim();
            if (n.isEmpty() && selected == Template.WEEKEND) n = templateName(selected);
            String s = start.getText().toString().trim();
            String e = end.getText().toString().trim();
            if (n.isEmpty()) {
                name.setError(t("Введите название", "Enter a name"));
                return;
            }
            if (!validDate(s) || !validDate(e) || (!s.isEmpty() && !e.isEmpty() && s.compareTo(e) > 0)) {
                end.setError(t("Проверьте даты", "Check dates"));
                return;
            }
            if (trip == null) createAndOpenTrip(n, s, e, selected);
            else {
                offerUndo(repository.updateTrip(trip.id, n, s, e));
                refresh(false);
            }
            d.dismiss();
        })));
        d.show();
    }
    private boolean validDate(String s){if(s.isEmpty())return true;try{LocalDate.parse(s);return s.matches("\\d{4}-\\d{2}-\\d{2}");}catch(Exception e){return false;}}
    private String emptyMessage(Trip trip) {
        if (trip.itemCount() == 0) return t("Добавьте первую вещь.", "Add your first item.");
        if (!query.isEmpty()) return remaining
                ? t("Среди несобранных вещей совпадений нет. Измените или сбросьте поиск.",
                    "No remaining items match. Change or clear the search.")
                : t("Ничего не найдено. Измените или сбросьте поиск.",
                    "No items match. Change or clear the search.");
        return t("Всё собрано. Можно выдохнуть.", "Everything is packed. Take a breath.");
    }
    private void searchItems() {
        LinearLayout box = form();
        EditText input = field(box, t("Название вещи, участник или сумка", "Item name, person or bag"),
                query, R.id.search_query, InputType.TYPE_CLASS_TEXT);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(160)});
        AlertDialog dialog = new FormDialog(t("Найти вещь", "Find item"),box);
        dialog.setButton(AlertDialog.BUTTON_POSITIVE,t("Найти","Search"),(DialogInterface.OnClickListener)null);
        dialog.setButton(AlertDialog.BUTTON_NEUTRAL,t("Сбросить поиск","Clear search"),(DialogInterface.OnClickListener)null);
        trackEditor(dialog,"search",-1);
        dialog.setOnShowListener(shown -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                query = input.getText().toString().trim();
                dialog.dismiss();
                refresh(false);
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> {
                query = "";
                dialog.dismiss();
                refresh(false);
            });
        });
        dialog.show();
    }
    private void itemEditor(Item item) {
        Trip trip = repository.getTrip(tripId);
        if (trip == null) return;
        LinearLayout form = form();
        EditText name = field(form, t("Название вещи","Item name"), item == null ? "" : item.name,
                R.id.item_name, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        EditText quantity = field(form, t("Количество","Quantity"), item == null ? "1" : String.valueOf(item.quantity),
                R.id.item_quantity, InputType.TYPE_CLASS_NUMBER);
        CheckBox important = new CheckBox(this);
        important.setId(R.id.important_item_checkbox);
        important.setText(R.string.item_important);
        important.setTextSize(16);
        important.setMinHeight(dp(48));
        important.setChecked(item != null && item.important);
        form.addView(important);

        ArrayList<Long> personIds = new ArrayList<>(), bagIds = new ArrayList<>();
        ArrayList<String> people = new ArrayList<>(), bags = new ArrayList<>();
        personIds.add(null);
        bagIds.add(null);
        people.add(t("Общее / без участника","Shared / no person"));
        bags.add(t("Без сумки","No bag"));
        for (Person member : trip.people) {
            personIds.add(member.id);
            people.add(member.name);
        }
        for (Bag tripBag : trip.bags) {
            bagIds.add(tripBag.id);
            bags.add(tripBag.name);
        }
        Spinner person = select(form, t("Участник","Person"), people, R.id.person_spinner);
        Spinner bag = select(form, t("Сумка","Bag"), bags, R.id.bag_spinner);
        if (item != null) {
            person.setSelection(Math.max(0, personIds.indexOf(item.personId)));
            bag.setSelection(Math.max(0, bagIds.indexOf(item.bagId)));
        }
        form.addView(button(t("＋ Добавить участника","＋ Add person"),
                view -> addOwnerFromItem(trip, true, personIds, people, person)));
        form.addView(button(t("＋ Добавить сумку","＋ Add bag"),
                view -> addOwnerFromItem(trip, false, bagIds, bags, bag)));
        AlertDialog itemDialog = dialog(item == null ? t("Добавить вещь","Add item") : t("Изменить вещь","Edit item"), form);
        trackEditor(itemDialog, "item", item == null ? -1 : item.id);
        itemDialog.setOnShowListener(window -> itemDialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> safe(() -> {
                    String itemName = name.getText().toString().trim();
                    if (itemName.isEmpty()) {
                        name.setError(t("Введите название","Enter a name"));
                        return;
                    }
                    int count;
                    try {
                        count = Integer.parseInt(quantity.getText().toString());
                    } catch (NumberFormatException error) {
                        count = 0;
                    }
                    if (count < 1 || count > 9999) {
                        quantity.setError(t("От 1 до 9999","Use 1 to 9999"));
                        return;
                    }
                    Long personId = personIds.get(person.getSelectedItemPosition());
                    Long bagId = bagIds.get(bag.getSelectedItemPosition());
                    if (item == null) {
                        repository.addItem(trip.id, itemName, count, personId, bagId, important.isChecked());
                    } else {
                        offerUndo(repository.updateItem(trip.id, item.id, itemName, count, personId, bagId,
                                important.isChecked()));
                    }
                    itemDialog.dismiss();
                    refresh(true);
                })));
        itemDialog.show();
    }
    private void addOwnerFromItem(Trip trip,boolean person,ArrayList<Long> ids,ArrayList<String> names,Spinner spinner){
        LinearLayout b=form();EditText name=field(b,t("Название","Name"),"",R.id.owner_name,InputType.TYPE_CLASS_TEXT);AlertDialog d=dialog(person?t("Добавить участника","Add person"):t("Добавить сумку","Add bag"),b);
        d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->safe(()->{String n=name.getText().toString().trim();if(n.isEmpty()){name.setError(t("Введите название","Enter a name"));return;}long id=person?repository.addPerson(trip.id,n):repository.addBag(trip.id,n);ids.add(id);names.add(n);spinner.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,names));spinner.setSelection(ids.size()-1);d.dismiss();refresh(true);})));d.show();
    }
    private Spinner select(LinearLayout b,String label,List<String> options,int id){b.addView(text(label,14,true));Spinner s=new Spinner(this);s.setId(id);s.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options));b.addView(s,new LinearLayout.LayoutParams(-1,dp(56)));return s;}
    private void itemMenu(Item item,View anchor){PopupMenu p=new PopupMenu(this,anchor);p.getMenu().add(t("Изменить вещь","Edit item")).setOnMenuItemClickListener(m->{itemEditor(item);return true;});p.getMenu().add(t("Удалить вещь","Delete item")).setOnMenuItemClickListener(m->{safe(()->{offerUndo(repository.deleteItem(tripId,item.id));refresh(true);});return true;});p.show();}
    private String copyName(String original){String suffix=t(" — копия"," — copy");int limit=Math.min(original.length(),120-suffix.length());if(limit>0&&limit<original.length()&&Character.isHighSurrogate(original.charAt(limit-1))&&Character.isLowSurrogate(original.charAt(limit)))limit--;return original.substring(0,limit)+suffix;}
    private void copyDialog(Trip trip){LinearLayout b=form();EditText name=field(b,t("Название копии","Copy name"),copyName(trip.title),R.id.copy_name,InputType.TYPE_CLASS_TEXT);CheckBox reset=new CheckBox(this);reset.setText(t("Сбросить отметки сборки","Reset packed marks"));reset.setTextSize(16);reset.setChecked(true);reset.setMinHeight(dp(48));reset.setId(R.id.reset_marks);b.addView(reset);b.addView(text(getString(R.string.item_copy_details),14,false));AlertDialog d=dialog(t("Копировать поездку","Copy trip"),b);trackEditor(d,"copy",trip.id);d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->safe(()->{if(name.getText().toString().trim().isEmpty()){name.setError(t("Введите название","Enter a name"));return;}long copy=repository.copyTrip(trip.id,name.getText().toString(),reset.isChecked());d.dismiss();openTrip(copy);})));d.show();}
    private void manageOwners(Trip trip){Trip fresh=repository.getTrip(trip.id);if(fresh==null)return;ArrayList<String> options=new ArrayList<>();options.add(t("＋ Добавить участника","＋ Add person"));options.add(t("＋ Добавить сумку","＋ Add bag"));for(Person p:fresh.people)options.add(t("Участник: ","Person: ")+p.name);for(Bag b:fresh.bags)options.add(t("Сумка: ","Bag: ")+b.name);new AlertDialog.Builder(this).setTitle(t("Участники и сумки","People and bags")).setItems(options.toArray(new String[0]),(d,i)->{if(i<2)ownerEditor(fresh,i==0,null,"");else if(i<2+fresh.people.size()){Person p=fresh.people.get(i-2);ownerActions(fresh,true,p.id,p.name);}else{Bag b=fresh.bags.get(i-2-fresh.people.size());ownerActions(fresh,false,b.id,b.name);}}).setNegativeButton(t("Готово","Done"),null).show();}
    private void ownerActions(Trip trip,boolean person,long id,String name){new AlertDialog.Builder(this).setTitle(name).setItems(new String[]{t("Переименовать","Rename"),t("Удалить (вещи останутся)","Delete (keep items)")},(d,i)->{if(i==0)ownerEditor(trip,person,id,name);else safe(()->{offerUndo(person?repository.deletePerson(trip.id,id):repository.deleteBag(trip.id,id));refresh(true);});}).show();}
    private void ownerEditor(Trip trip,boolean person,Long id,String old){LinearLayout b=form();EditText n=field(b,t("Название","Name"),old,R.id.owner_name,InputType.TYPE_CLASS_TEXT);AlertDialog d=dialog(person?t("Участник","Person"):t("Сумка","Bag"),b);d.setOnShowListener(x->d.getButton(-1).setOnClickListener(v->safe(()->{String name=n.getText().toString().trim();if(name.isEmpty()){n.setError(t("Введите название","Enter a name"));return;}if(id==null){if(person)repository.addPerson(trip.id,name);else repository.addBag(trip.id,name);}else offerUndo(person?repository.updatePerson(trip.id,id,name):repository.updateBag(trip.id,id,name));d.dismiss();refresh(true);})));d.show();}
    public PackingRepository repositoryForTests(){return repository;}
    public long currentTripIdForTests(){return tripId;}
    private static final class Entry{final long id;final String type;final Object value;Entry(long i,String t,Object v){id=i;type=t;value=v;}}
    private final class TripNavigation extends RecyclerView.Adapter<TripNavigation.Holder> {
        TripNavigation(){setHasStableIds(true);}
        @Override public int getItemCount(){return repository.listTrips().size();}
        @Override public long getItemId(int position){return repository.listTrips().get(position).id;}
        @Override public Holder onCreateViewHolder(ViewGroup parent,int type){LinearLayout box=column();box.setPadding(0,dp(4),0,dp(4));box.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));Button open=button("",null);open.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);open.setPadding(dp(14),dp(12),dp(14),dp(12));box.addView(open,new LinearLayout.LayoutParams(-1,-2));return new Holder(box,open);}
        @Override public void onBindViewHolder(Holder holder,int position){Trip trip=repository.listTrips().get(position);holder.open.setText(trip.title+"\n"+t("Собрано ","Packed ")+trip.packedCount()+" / "+trip.itemCount());holder.open.setContentDescription(t("Открыть поездку ","Open trip ")+trip.title);holder.open.setSelected(trip.id==tripId);holder.open.setBackground(round(trip.id==tripId?0xffdcebe3:Color.WHITE,14));holder.open.setOnClickListener(v->openTrip(trip.id));}
        final class Holder extends RecyclerView.ViewHolder{final Button open;Holder(LinearLayout box,Button open){super(box);this.open=open;}}
    }
    private final class Rows extends RecyclerView.Adapter<Rows.Holder>{
        final ArrayList<Entry> data=new ArrayList<>();Rows(){setHasStableIds(true);}
        @Override public int getItemCount(){return data.size();}@Override public long getItemId(int i){return data.get(i).id;}
        @Override public Holder onCreateViewHolder(ViewGroup p,int type){LinearLayout v=column();v.setPadding(dp(16),dp(8),dp(16),dp(8));v.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));return new Holder(v);}
        @Override public void onBindViewHolder(Holder h,int position){LinearLayout box=h.box;box.removeAllViews();box.setPadding(dp(16),dp(8),dp(16),dp(8));Entry e=data.get(position);Trip trip=tripId<0?null:repository.getTrip(tripId);
            if(e.type.equals("intro")){box.addView(text(t("Легче собраться.","Ready to go."),30,true));TextView sub=text(t("Кому. В какую сумку. Что осталось.","Whose item. Which bag. What is left."),16,false);sub.setTextColor(MUTED);box.addView(sub);}
            else if(e.type.equals("starter_templates")){showStarterTemplates(box);}
            else if(e.type.equals("empty")){box.setPadding(dp(24),dp(28),dp(24),dp(28));box.addView(text((String)e.value,18,false));}
            else if(e.type.equals("group")){showGroupHeader(box,(PackingGroupView.Summary)e.value);}
            else if(e.type.equals("trip")||e.type.equals("hero")){Trip v=(Trip)e.value;LinearLayout card=column();card.setPadding(dp(16),dp(14),dp(16),dp(14));card.setBackground(round(Color.WHITE,18));LinearLayout header=row();TextView n=text(v.title,e.type.equals("hero")?26:22,true);header.addView(n,new LinearLayout.LayoutParams(0,-2,1));Button more=button("⋮",b->tripMenu(v,b));more.setContentDescription(t("Действия с поездкой ","Trip actions ")+v.title);header.addView(more,new LinearLayout.LayoutParams(dp(48),dp(48)));card.addView(header);
                if(!v.startDate.isEmpty()||!v.endDate.isEmpty())card.addView(text(v.startDate+(v.endDate.isEmpty()?"":" — "+v.endDate),14,false));int packed=0;for(Item i:v.items)if(i.packed)packed++;card.addView(text(t("Собрано ","Packed ")+packed+" / "+v.items.size(),16,true));ProgressBar progress=new ProgressBar(MainActivity.this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(Math.max(1,v.items.size()));progress.setProgress(packed);card.addView(progress,new LinearLayout.LayoutParams(-1,dp(12)));
                if(e.type.equals("trip")){Button open=button(t("Открыть список →","Open list →"),b->openTrip(v.id));card.addView(open);}else{Button owners=button(t("Участники и сумки","People and bags"),b->manageOwners(v));owners.setId(R.id.owners_button);card.addView(owners);Button share=button(t("Поделиться списком","Share list"),b->shareTrip(v));share.setId(R.id.share_button);card.addView(share);}box.addView(card);}
            else if(e.type.equals("filters")){Button search=button(query.isEmpty()?t("Найти вещь","Find item"):t("Поиск: ","Search: ")+query,v->searchItems());search.setId(R.id.search_button);box.addView(search);CheckBox filter=new CheckBox(MainActivity.this);filter.setId(R.id.remaining_filter);filter.setText(t("Осталось собрать","Remaining to pack"));filter.setTextSize(16);filter.setMinHeight(dp(48));filter.setChecked(remaining);filter.setOnCheckedChangeListener((b,c)->{remaining=c;refresh(true);});box.addView(filter);Button group=button(t("Группировка: ","Group: ")+(grouping==Grouping.NONE?t("по порядку","in order"):grouping==Grouping.PERSON?t("по участнику","by person"):t("по сумке","by bag")),v->new AlertDialog.Builder(MainActivity.this).setTitle(t("Группировка","Group items")).setSingleChoiceItems(new String[]{t("По порядку","In order"),t("По участнику","By person"),t("По сумке","By bag")},grouping.ordinal(),(d,i)->{grouping=Grouping.values()[i];d.dismiss();refresh(false);}).show());group.setId(R.id.group_button);box.addView(group);}
            else if (e.type.equals("item")) {
                Item item = (Item) e.value;
                LinearLayout itemRow = row();
                itemRow.setPadding(dp(8), dp(6), dp(4), dp(6));
                itemRow.setBackground(round(item.packed ? 0xffe5eee6 : Color.WHITE, 14));
                String person = trip.personName(item.personId);
                String bag = trip.bagName(item.bagId);
                String facts = (person.isEmpty() ? t("Общее","Shared") : person)
                        + " · " + (bag.isEmpty() ? t("Без сумки","No bag") : bag);
                String itemTitle = item.name + " × " + item.quantity;
                String importantLabel = getString(R.string.item_important);
                CheckBox mark = new CheckBox(MainActivity.this);
                mark.setChecked(item.packed);
                mark.setMinHeight(dp(48));
                mark.setContentDescription(t("Собрано: ","Packed: ") + itemTitle + " · " + facts
                        + (item.important ? " · " + importantLabel : ""));
                mark.setTag("packed_" + item.id);
                mark.setOnCheckedChangeListener((view, checked) -> safe(() -> changePackedMark(item, checked)));
                itemRow.addView(mark, new LinearLayout.LayoutParams(dp(48), -2));

                LinearLayout detail = column();
                detail.addView(text(itemTitle, 18, true));
                TextView metadata = text(facts, 14, false);
                metadata.setTextColor(MUTED);
                detail.addView(metadata);
                if (item.important) {
                    TextView badge = text(importantLabel, 14, true);
                    badge.setTextColor(TEAL);
                    detail.addView(badge);
                }
                detail.setOnClickListener(view -> itemEditor(item));
                detail.setPadding(0, dp(4), 0, dp(4));
                detail.setMinimumHeight(dp(48));
                itemRow.addView(detail, new LinearLayout.LayoutParams(0, -2, 1));
                Button more = button("⋮", view -> itemMenu(item, view));
                more.setContentDescription(t("Действия с вещью ","Item actions ") + item.name);
                itemRow.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
                box.addView(itemRow);
            }
        }
        final class Holder extends RecyclerView.ViewHolder{final LinearLayout box;Holder(LinearLayout v){super(v);box=v;}}
    }
}
