package com.aireader.v1;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {
    private static final int OPEN_FILE = 41;
    private EditText input;
    private TextView status, speedLabel, fileLabel;
    private Button playPauseButton;
    private Switch emotionSwitch;
    private SeekBar speedSeek;
    private TextToSpeech tts;
    private SharedPreferences prefs;

    private boolean ttsReady = false;
    private boolean isReading = false;
    private boolean isPaused = false;
    private int currentIndex = 0;
    private List<SpeechPart> parts = new ArrayList<>();
    private final ContextAnalyzer analyzer = new ContextAnalyzer();
    private float baseRate = .95f;
    private Voice selectedViVoice, selectedEnVoice;

    private Uri currentFileUri;
    private String currentFileName = "";
    private int loadedTextHash = 0;

    private static final class SpeechPart {
        final String text;
        final boolean english;
        final boolean sentenceEnd;
        SpeechPart(String text, boolean english, boolean sentenceEnd) {
            this.text = text; this.english = english; this.sentenceEnd = sentenceEnd;
        }
    }

    private static final Set<String> EN_WORDS = new HashSet<>(Arrays.asList(
            "a","an","the","i","you","he","she","it","we","they","me","my","your","his","her","our","their",
            "is","am","are","was","were","be","been","being","do","does","did","have","has","had","can","could",
            "will","would","should","may","might","must","and","or","but","if","because","so","to","of","in","on",
            "at","for","from","with","without","this","that","these","those","what","why","when","where","who","how",
            "hello","hi","thanks","thank","please","sorry","yes","no","okay","ok","good","morning","night","love",
            "like","want","need","know","think","feel","go","come","see","look","say","said","tell","told","everything",
            "nothing","something","english","today","tomorrow","yesterday","home","school","work","friend","door","open","opened",
            "playing","play","game","games","reader","file","pdf","book","chapter","read","reading","voice","beautiful","world"
    ));

    private static final Set<String> VI_WORDS = new HashSet<>(Arrays.asList(
            "toi","ban","anh","chi","em","la","va","cua","co","khong","mot","nhung","nay","do","di","den","ve","cho",
            "voi","tai","sao","khi","neu","thi","rat","dang","da","se","muon","can","biet","thay","noi","nghe","hoc","lam",
            "trong","ngoai","tren","duoi","sau","truoc","cung","lai","roi","van","day","kia","nguoi","viec","thich","doc","sach"
    ));

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("reader_progress", MODE_PRIVATE);
        PDFBoxResourceLoader.init(getApplicationContext());
        setContentView(buildUi());
        tts = new TextToSpeech(this, this);
    }

    private View buildUi() {
        int pad = dp(16);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad,pad,pad,pad);
        scroll.addView(root, new ScrollView.LayoutParams(-1,-2));

        TextView title = new TextView(this);
        title.setText("AI Reader V3"); title.setTextSize(28); title.setTextColor(Color.BLACK); title.setTypeface(null,1);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Việt + English trong cùng câu • nhớ vị trí • TXT/PDF");
        sub.setTextSize(15); sub.setPadding(0,dp(4),0,dp(12)); root.addView(sub);

        LinearLayout fileRow = new LinearLayout(this); fileRow.setOrientation(LinearLayout.HORIZONTAL);
        Button open = button("📂 Mở TXT / PDF"); Button restart = button("↺ Đọc từ đầu");
        fileRow.addView(open, weight()); fileRow.addView(restart, weight()); root.addView(fileRow);
        open.setOnClickListener(v -> openFilePicker());
        restart.setOnClickListener(v -> restartFromBeginning());

        fileLabel = new TextView(this); fileLabel.setText("Chưa mở file • có thể dán văn bản trực tiếp");
        fileLabel.setTextSize(13); fileLabel.setPadding(0,dp(8),0,dp(8)); root.addView(fileLabel);

        input = new EditText(this);
        input.setHint("Dán văn bản, hoặc mở file TXT/PDF..."); input.setGravity(Gravity.TOP|Gravity.START);
        input.setMinLines(12); input.setTextSize(17);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setText("Tôi thích playing games, nhưng hôm nay tôi muốn read a book. She smiled and said, \"Hello, how are you?\" Tôi mỉm cười và trả lời rằng mình vẫn ổn.");
        root.addView(input,new LinearLayout.LayoutParams(-1,dp(300)));

        emotionSwitch = new Switch(this); emotionSwitch.setText("Tự động cảm xúc theo ngữ cảnh");
        emotionSwitch.setChecked(true); emotionSwitch.setPadding(0,dp(12),0,dp(6)); root.addView(emotionSwitch);

        speedLabel = new TextView(this); speedLabel.setText("Tốc độ nền: 0.95×"); root.addView(speedLabel);
        speedSeek = new SeekBar(this); speedSeek.setMax(100); speedSeek.setProgress(45);
        speedSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int p,boolean f){baseRate=.50f+p/100f; speedLabel.setText(String.format(Locale.US,"Tốc độ nền: %.2f×",baseRate));}
            public void onStartTrackingTouch(SeekBar s){} public void onStopTrackingTouch(SeekBar s){}
        }); root.addView(speedSeek);

        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); row.setPadding(0,dp(12),0,0);
        playPauseButton=button("▶ Đọc"); Button stop=button("■ Dừng"); Button voice=button("🎙 Giọng");
        row.addView(playPauseButton,weight()); row.addView(stop,weight()); row.addView(voice,weight()); root.addView(row);
        playPauseButton.setOnClickListener(v->toggleReadPause()); stop.setOnClickListener(v->stopReading()); voice.setOnClickListener(v->chooseVoice());

        status = new TextView(this); status.setText("Đang khởi tạo giọng đọc..."); status.setTextSize(15); status.setPadding(0,dp(18),0,dp(8)); root.addView(status);
        TextView note = new TextView(this);
        note.setText("V3 đổi voice theo từng cụm trong cùng câu. Tiến độ của mỗi file được lưu tự động. PDF dạng ảnh scan chưa có chữ thật sẽ chưa đọc được.");
        note.setTextSize(13); note.setTextColor(Color.DKGRAY); root.addView(note);
        return scroll;
    }

    private Button button(String t){Button b=new Button(this);b.setText(t);b.setAllCaps(false);return b;}
    private LinearLayout.LayoutParams weight(){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMargins(dp(2),0,dp(2),0);return p;}

    private void openFilePicker(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"text/plain","application/pdf"}); startActivityForResult(i,OPEN_FILE);
    }

    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode!=OPEN_FILE||resultCode!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        try{getContentResolver().takePersistableUriPermission(uri,data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION));}catch(Exception ignored){}
        loadFile(uri);
    }

    private void loadFile(Uri uri){
        stopReading(); currentFileUri=uri; currentFileName=getDisplayName(uri); fileLabel.setText("Đang mở: "+currentFileName+" ..."); status.setText("Đang đọc nội dung file...");
        new Thread(()->{
            try{
                String mime=getContentResolver().getType(uri); String lower=currentFileName.toLowerCase(Locale.ROOT); String text;
                if("application/pdf".equals(mime)||lower.endsWith(".pdf")) text=extractPdf(uri); else text=readTextFile(uri);
                final String loaded=text==null?"":text.trim();
                runOnUiThread(()->{
                    if(loaded.isEmpty()){status.setText("Không tìm thấy văn bản có thể đọc trong file này.");return;}
                    input.setText(loaded); loadedTextHash=loaded.hashCode(); parts=buildSpeechParts(loaded);
                    int saved=prefs.getInt(progressKey(),0);
                    boolean finished=saved>=parts.size()&&parts.size()>0;
                    currentIndex=finished?0:Math.max(0,Math.min(saved,Math.max(0,parts.size()-1)));
                    fileLabel.setText("📄 "+currentFileName+" • "+parts.size()+" đoạn đọc");
                    if(finished) status.setText("File này đã đọc xong trước đó • bấm Đọc để đọc lại.");
                    else if(saved>0) status.setText("Đã nhớ vị trí • tiếp tục từ "+(currentIndex+1)+"/"+parts.size()+" ("+progressPercent()+"%)");
                    else status.setText("File đã sẵn sàng • bắt đầu từ đầu.");
                });
            }catch(Exception e){runOnUiThread(()->status.setText("Không mở được file: "+e.getClass().getSimpleName()));}
        }).start();
    }

    private String readTextFile(Uri uri)throws Exception{
        StringBuilder sb=new StringBuilder(); try(InputStream in=getContentResolver().openInputStream(uri); BufferedReader br=new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))){
            String line; while((line=br.readLine())!=null)sb.append(line).append('\n');
        } String s=sb.toString(); if(s.startsWith("\uFEFF"))s=s.substring(1); return s;
    }

    private String extractPdf(Uri uri)throws Exception{
        try(InputStream in=getContentResolver().openInputStream(uri); PDDocument doc=PDDocument.load(in)){
            PDFTextStripper stripper=new PDFTextStripper(); stripper.setSortByPosition(true); return stripper.getText(doc);
        }
    }

    private String getDisplayName(Uri uri){
        try(Cursor c=getContentResolver().query(uri,null,null,null,null)){
            if(c!=null&&c.moveToFirst()){int i=c.getColumnIndex(OpenableColumns.DISPLAY_NAME);if(i>=0)return c.getString(i);}
        }catch(Exception ignored){} return "Tài liệu";
    }

    @Override public void onInit(int result){
        if(result!=TextToSpeech.SUCCESS){status.setText("Không khởi tạo được TTS.");return;}
        chooseBestVoices(); applyVoice(false);
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener(){
            @Override public void onStart(String id){int idx=parseIndex(id); if(idx>=0){currentIndex=idx; saveProgress(idx); runOnUiThread(()->updateReadingStatus(idx));}}
            @Override public void onError(String id){runOnUiThread(()->{isReading=false;isPaused=false;playPauseButton.setText("▶ Đọc");status.setText("Có lỗi khi đọc đoạn hiện tại.");});}
            @Override public void onDone(String id){
                int idx=parseIndex(id); if(idx<0)return;
                runOnUiThread(()->{
                    if(!isReading||isPaused)return;
                    int next=idx+1; currentIndex=next; saveProgress(next);
                    if(next>=parts.size()){isReading=false;isPaused=false;playPauseButton.setText("▶ Đọc");currentIndex=0;status.setText("Đã đọc xong file/văn bản.");return;}
                    speakCurrentPart();
                });
            }
        });
        ttsReady=true; status.setText("Sẵn sàng • VI/EN theo từng cụm");
    }

    private void chooseBestVoices(){
        Set<Voice> voices=tts.getVoices(); if(voices==null)return; int bestVi=Integer.MIN_VALUE,bestEn=Integer.MIN_VALUE;
        for(Voice v:voices){Locale l=v.getLocale();if(l==null)continue;int quality=v.getQuality()+(v.isNetworkConnectionRequired()?0:40);
            if("vi".equals(l.getLanguage())){int s=quality+("VN".equalsIgnoreCase(l.getCountry())?400:0);if(s>bestVi){bestVi=s;selectedViVoice=v;}}
            if("en".equals(l.getLanguage())){int s=quality+("US".equalsIgnoreCase(l.getCountry())?600:("GB".equalsIgnoreCase(l.getCountry())?400:0));if(s>bestEn){bestEn=s;selectedEnVoice=v;}}
        }
    }

    private void applyVoice(boolean english){
        if(english){if(selectedEnVoice!=null)tts.setVoice(selectedEnVoice);else tts.setLanguage(Locale.US);}
        else{if(selectedViVoice!=null)tts.setVoice(selectedViVoice);else tts.setLanguage(new Locale("vi","VN"));}
    }

    private void toggleReadPause(){
        if(!ttsReady){Toast.makeText(this,"TTS chưa sẵn sàng",Toast.LENGTH_SHORT).show();return;}
        if(isReading&&!isPaused){isPaused=true;tts.stop();playPauseButton.setText("▶ Tiếp tục");status.setText("Đã tạm dừng tại "+(currentIndex+1)+"/"+Math.max(1,parts.size()));saveProgress(currentIndex);return;}
        if(isPaused){isPaused=false;isReading=true;playPauseButton.setText("⏸ Tạm dừng");speakCurrentPart();return;}
        String text=input.getText().toString().trim(); if(text.isEmpty()){Toast.makeText(this,"Hãy nhập hoặc mở văn bản trước",Toast.LENGTH_SHORT).show();return;}
        if(currentFileUri!=null&&text.hashCode()!=loadedTextHash){currentFileUri=null;currentFileName="";currentIndex=0;fileLabel.setText("Văn bản đã chỉnh sửa • không gắn với file");}
        if(parts.isEmpty()||currentIndex>=parts.size()||text.hashCode()!=loadedTextHash&&currentFileUri==null){parts=buildSpeechParts(text); if(currentIndex>=parts.size())currentIndex=0;}
        if(parts.isEmpty())return; isReading=true;isPaused=false;playPauseButton.setText("⏸ Tạm dừng");speakCurrentPart();
    }

    private void speakCurrentPart(){
        if(!isReading||isPaused||currentIndex<0||currentIndex>=parts.size())return;
        SpeechPart part=parts.get(currentIndex); applyVoice(part.english);
        EmotionProfile p=analyzer.analyze(part.text,baseRate,emotionSwitch.isChecked()); tts.setSpeechRate(p.rate);tts.setPitch(p.pitch);
        Bundle params=new Bundle();params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME,p.volume);
        tts.speak(part.text,TextToSpeech.QUEUE_FLUSH,params,"p_"+currentIndex+"_"+System.nanoTime());
    }

    private List<SpeechPart> buildSpeechParts(String text){
        List<SpeechPart> out=new ArrayList<>(); String[] sentences=text.replace("\r","").trim().split("(?<=[.!?…])\\s+|\\n+");
        for(String s:sentences){String sentence=s.trim();if(!sentence.isEmpty())segmentSentence(sentence,out);}
        if(out.isEmpty()&&!text.trim().isEmpty())segmentSentence(text.trim(),out); return out;
    }

    private void segmentSentence(String sentence,List<SpeechPart> out){
        String[] tokens=sentence.split("\\s+"); if(tokens.length==0)return; int[] strong=new int[tokens.length];Arrays.fill(strong,-1);int vi=0,en=0;
        for(int i=0;i<tokens.length;i++){int l=strongLanguage(tokens[i]);strong[i]=l;if(l==0)vi++;else if(l==1)en++;}
        int defaultLang=vi>0?0:(en>=2?1:0); int[] langs=new int[tokens.length];
        for(int i=0;i<tokens.length;i++){
            if(strong[i]>=0){langs[i]=strong[i];continue;}
            int prev=-1,next=-1;for(int p=i-1;p>=0;p--)if(strong[p]>=0){prev=strong[p];break;}for(int n=i+1;n<tokens.length;n++)if(strong[n]>=0){next=strong[n];break;}
            langs[i]=(prev>=0&&prev==next)?prev:defaultLang;
        }
        StringBuilder buf=new StringBuilder();int current=langs[0];
        for(int i=0;i<tokens.length;i++){
            if(langs[i]!=current&&buf.length()>0){out.add(new SpeechPart(buf.toString().trim(),current==1,false));buf.setLength(0);current=langs[i];}
            if(buf.length()>0)buf.append(' ');buf.append(tokens[i]);
        }
        if(buf.length()>0)out.add(new SpeechPart(buf.toString().trim(),current==1,true));
    }

    private int strongLanguage(String token){
        String raw=token.toLowerCase(Locale.ROOT); if(containsVietnameseDiacritics(raw))return 0;
        String clean=raw.replaceAll("[^a-z']",""); if(clean.isEmpty())return -1;
        if(VI_WORDS.contains(clean))return 0; if(EN_WORDS.contains(clean))return 1;
        if(clean.contains("'")||clean.endsWith("ing")||clean.endsWith("tion")||clean.endsWith("ness")||clean.endsWith("ment")||clean.endsWith("able")||clean.endsWith("ly"))return 1;
        return -1;
    }

    private boolean containsVietnameseDiacritics(String s){return s.matches(".*[ăâđêôơưáàảãạấầẩẫậắằẳẵặéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ].*");}
    private int parseIndex(String id){try{if(id==null||!id.startsWith("p_"))return-1;int second=id.indexOf('_',2);return Integer.parseInt(id.substring(2,second));}catch(Exception e){return-1;}}

    private void updateReadingStatus(int idx){if(idx<0||idx>=parts.size())return;SpeechPart p=parts.get(idx);status.setText("Đoạn "+(idx+1)+"/"+parts.size()+" • "+(p.english?"EN":"VI")+" • "+progressPercent()+"%");}
    private int progressPercent(){if(parts.isEmpty())return 0;return Math.min(100,Math.round(currentIndex*100f/parts.size()));}

    private String progressKey(){return currentFileUri==null?null:"pos_"+Integer.toHexString(currentFileUri.toString().hashCode());}
    private void saveProgress(int pos){String k=progressKey();if(k!=null)prefs.edit().putInt(k,Math.max(0,pos)).apply();}

    private void restartFromBeginning(){
        if(tts!=null)tts.stop();isReading=false;isPaused=false;currentIndex=0;saveProgress(0);playPauseButton.setText("▶ Đọc");
        status.setText("Đã đưa vị trí về đầu"+(currentFileName.isEmpty()?".":" của "+currentFileName+"."));
    }

    private void stopReading(){if(tts!=null)tts.stop();isReading=false;isPaused=false;saveProgress(currentIndex);playPauseButton.setText("▶ Đọc");if(status!=null)status.setText("Đã dừng • vị trí đã được ghi nhớ.");}

    private void chooseVoice(){
        if(!ttsReady)return;Set<Voice> all=tts.getVoices();if(all==null||all.isEmpty())return;List<Voice> voices=new ArrayList<>();
        for(Voice v:all){Locale l=v.getLocale();if(l!=null&&("vi".equals(l.getLanguage())||"en".equals(l.getLanguage())))voices.add(v);}
        voices.sort((a,b)->{int q=Integer.compare(b.getQuality(),a.getQuality());return q!=0?q:a.getName().compareTo(b.getName());});
        int max=Math.min(voices.size(),50);String[] names=new String[max];for(int i=0;i<max;i++){Voice v=voices.get(i);names[i]=v.getName()+" • "+v.getLocale().toLanguageTag()+(v.isNetworkConnectionRequired()?" • online":" • offline");}
        new AlertDialog.Builder(this).setTitle("Chọn giọng Việt / English").setItems(names,(d,w)->{Voice v=voices.get(w);if("en".equals(v.getLocale().getLanguage()))selectedEnVoice=v;else selectedViVoice=v;status.setText("Đã chọn "+v.getLocale().toLanguageTag()+": "+v.getName());}).setNegativeButton("Hủy",null).show();
    }

    private int dp(int v){return(int)(v*getResources().getDisplayMetrics().density+.5f);}
    @Override protected void onDestroy(){saveProgress(currentIndex);if(tts!=null){tts.stop();tts.shutdown();}super.onDestroy();}
}
