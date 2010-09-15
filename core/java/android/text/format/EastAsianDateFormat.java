/*
 * Copyright (C) 2006 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.text.format;

import java.io.Serializable;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;

import android.content.res.Resources;
import android.util.Log;
/**
Utility class for producing strings in Chinese Calendar for a specific date.

<p>
This class takes as inputs a Calendar and a Locale to support different East Asian Calendar(such as China,Koeran,Japan).
</p>
*/
public class EastAsianDateFormat implements Serializable {
	private static final long serialVersionUID = -8521430761631081331L;
	private static final String TAG = "EastAsianDateFormat";
	
	private static final int[] sMonthsEastAisan = new int [] {
        com.android.internal.R.string.month_eastaisan_january,
        com.android.internal.R.string.month_eastaisan_february,
        com.android.internal.R.string.month_eastaisan_march,
        com.android.internal.R.string.month_eastaisan_april,
        com.android.internal.R.string.month_eastaisan_may,
        com.android.internal.R.string.month_eastaisan_june,
        com.android.internal.R.string.month_eastaisan_july,
        com.android.internal.R.string.month_eastaisan_august,
        com.android.internal.R.string.month_eastaisan_september,
        com.android.internal.R.string.month_eastaisan_october,
        com.android.internal.R.string.month_eastaisan_november,
        com.android.internal.R.string.month_eastaisan_december,
    };
	private static final int[] sDatesEastAisan = new int [] {
        com.android.internal.R.string.date_eastaisan_1,
        com.android.internal.R.string.date_eastaisan_2,
        com.android.internal.R.string.date_eastaisan_3,
        com.android.internal.R.string.date_eastaisan_4,
        com.android.internal.R.string.date_eastaisan_5,
        com.android.internal.R.string.date_eastaisan_6,
        com.android.internal.R.string.date_eastaisan_7,
        com.android.internal.R.string.date_eastaisan_8,
        com.android.internal.R.string.date_eastaisan_9,
        com.android.internal.R.string.date_eastaisan_10,
        com.android.internal.R.string.date_eastaisan_11,
        com.android.internal.R.string.date_eastaisan_12,
        com.android.internal.R.string.date_eastaisan_13,
        com.android.internal.R.string.date_eastaisan_14,
        com.android.internal.R.string.date_eastaisan_15,
        com.android.internal.R.string.date_eastaisan_16,
        com.android.internal.R.string.date_eastaisan_17,
        com.android.internal.R.string.date_eastaisan_18,
        com.android.internal.R.string.date_eastaisan_19,
        com.android.internal.R.string.date_eastaisan_20,
        com.android.internal.R.string.date_eastaisan_21,
        com.android.internal.R.string.date_eastaisan_22,
        com.android.internal.R.string.date_eastaisan_23,
        com.android.internal.R.string.date_eastaisan_24,
        com.android.internal.R.string.date_eastaisan_25,
        com.android.internal.R.string.date_eastaisan_26,
        com.android.internal.R.string.date_eastaisan_27,
        com.android.internal.R.string.date_eastaisan_28,
        com.android.internal.R.string.date_eastaisan_29,
        com.android.internal.R.string.date_eastaisan_30,
    };
	private static final int sMonthEastAisanLeap = com.android.internal.R.string.month_eastaisan_leap;
	
	
	private Calendar c;
	private Locale locale;
	/**
     * An integer array of calendar fields. The length is {@code FIELD_COUNT}.
     */
	protected int[] fields;
	
	/**
     * This is the total number of fields in this class.
     */
	public static final int FILED_COUNT = 4;
	
	/**
     * Field number for {@code get} and {@code set} indicating the
     * year. 
     */
	public static final int YEAR = 0;
	/**
     * Field number for {@code get} and {@code set} indicating the
     * month of the year. The
     * first day of the month has value 0.
     */
	public static final int MONTH = 1;
	/**
     * Field number for {@code get} and {@code set} indicating the
     * day of the month. The
     * first day of the month has value 0.
     */
	public static final int DATE = 2;
	/**
     * Field number for {@code get} indicating the
     * leap month of the month. The
     */
	public static final int LEAPMONTH = 3;
	public int[][] yinfo;
	private Calendar maxDate;
	private Calendar minDate;
	/**
     * Constructs a {@code EastAsianDateFormat} instance using the specified {@code Calendar} and {@code Locale}.
     *
     * @param c
     *            the calendar.
     * @param locale
     *            the locale.
     */	
	public EastAsianDateFormat(Calendar c,Locale locale)
	{
		this.c = c;
		this.locale = locale;
		this.fields = new int[FILED_COUNT];
		
		if(Locale.PRC.equals(this.locale) || Locale.TAIWAN.equals(this.locale))
		{
			 this.yinfo = new int[][] { 
						{0,2,19,19168},{0,2,8,42352},{5,1,29,21096},{0,2,16,53856},{0,2,4,55632},{4,1,25,27304},{0,2,13,22176},{0,2,2,39632},{2,1,22,19176},{0,2,10,19168},{6,1,30,42200},{0,2,18,42192},{0,2,6,53840},{5,1,26,54568},{0,2,14,46400},{0,2,3,54944},
						{2,1,23,38608},{0,2,11,38320},{7,2,1,18872},{0,2,20,18800},{0,2,8,42160},{5,1,28,45656},{0,2,16,27216},{0,2,5,27968},{4,1,24,44456},{0,2,13,11104},{0,2,2,38256},{2,1,23,18808},{0,2,10,18800},{6,1,30,25776},{0,2,17,54432},{0,2,6,59984},
						{5,1,26,27976},{0,2,14,23248},{0,2,4,11104},{3,1,24,37744},{0,2,11,37600},{7,1,31,51560},{0,2,19,51536},{0,2,8,54432},{6,1,27,55888},{0,2,15,46416},{0,2,5,22176},{4,1,25,43736},{0,2,13,9680},{0,2,2,37584},{2,1,22,51544},{0,2,10,43344},
						{7,1,29,46248},{0,2,17,27808},{0,2,6,46416},{5,1,27,21928},{0,2,14,19872},{0,2,3,42416},{3,1,24,21176},{0,2,12,21168},{8,1,31,43344},{0,2,18,59728},{0,2,8,27296},{6,1,28,44368},{0,2,15,43856},{0,2,5,19296},{4,1,25,42352},{0,2,13,42352},
						{0,2,2,21088},{3,1,21,59696},{0,2,9,55632},{7,1,30,23208},{0,2,17,22176},{0,2,6,38608},{5,1,27,19176},{0,2,15,19152},{0,2,3,42192},{4,1,23,53864},{0,2,11,53840},{8,1,31,54568},{0,2,18,46400},{0,2,7,46752},{6,1,28,38608},{0,2,16,38320},
						{0,2,5,18864},{4,1,25,42168},{0,2,13,42160},{10,2,2,45656},{0,2,20,27216},{0,2,9,27968},{6,1,29,44448},{0,2,17,43872},{0,2,6,38256},{5,1,27,18808},{0,2,15,18800},{0,2,4,25776},{3,1,23,27216},{0,2,10,59984},{8,1,31,27432},{0,2,19,23232},
						{0,2,7,43872},{5,1,28,37736},{0,2,16,37600},{0,2,5,51552},{4,1,24,54440},{0,2,12,54432},{0,2,1,55888},{2,1,22,23208},{0,2,9,22176},{7,1,29,43736},{0,2,18,9680},{0,2,7,37584},{5,1,26,51544},{0,2,14,43344},{0,2,3,46240},{4,1,23,46416},
						{0,2,10,44368},{9,1,31,21928},{0,2,19,19360},{0,2,8,42416},{6,1,28,21176},{0,2,16,21168},{0,2,5,43312},{4,1,25,29864},{0,2,12,27296},{0,2,1,44368},{2,1,22,19880},{0,2,10,19296},{6,1,29,42352},{0,2,17,42208},{0,2,6,53856},{5,1,26,59696},
						{0,2,13,54576},{0,2,3,23200},{3,1,23,27472},{0,2,11,38608},{11,1,31,19176},{0,2,19,19152},{0,2,8,42192},{6,1,28,53848},{0,2,15,53840},{0,2,4,54560},{5,1,24,55968},{0,2,12,46496},{0,2,1,22224},{2,1,22,19160},{0,2,10,18864},{7,1,30,42168},
						{0,2,17,42160},{0,2,6,43600},{5,1,26,46376},{0,2,14,27936},{0,2,2,44448},{3,1,23,21936},{0,2,11,37744},{8,2,1,18808},{0,2,19,18800},{0,2,8,25776},{6,1,28,27216},{0,2,15,59984},{0,2,4,27424},{4,1,24,43872},{0,2,12,43744},{0,2,2,37600},
						{3,1,21,51568},{0,2,9,51552},{7,1,29,54440},{0,2,17,54432},{0,2,5,55888},{5,1,26,23208},{0,2,14,22176},{0,2,3,42704},{4,1,23,21224},{0,2,11,21200},{8,1,31,43352},{0,2,19,43344},{0,2,7,46240},{6,1,27,46416},{0,2,15,44368},{0,2,5,21920},
						{4,1,24,42448},{0,2,12,42416},{0,2,2,21168},{3,1,22,43320},{0,2,9,26928},{7,1,29,29336},{0,2,17,27296},{0,2,6,44368},{5,1,26,19880},{0,2,14,19296},{0,2,3,42352},{4,1,24,21104},{0,2,10,53856},{8,1,30,59696},{0,2,18,54560},{0,2,7,55968},
						{6,1,27,27472},{0,2,15,22224},{0,2,5,19168},{4,1,25,42216},{0,2,12,42192},{0,2,1,53584},{2,1,21,55592},{0,2,9,54560}
			 };
			 
			 this.minDate = new GregorianCalendar(1901,this.yinfo[0][1],this.yinfo[0][2]);
			 this.maxDate = new GregorianCalendar(this.minDate.get(Calendar.YEAR) + this.yinfo.length,this.yinfo[this.yinfo.length-1][1],this.yinfo[this.yinfo.length-1][2]);
			 int lastyearmask = this.yinfo[this.yinfo.length-1][3];
			 int lastyearmonths = this.yinfo[this.yinfo.length-1][0] == 0 ? 12 :13;
			 for(int i = 0 ; i < lastyearmonths ;i++)
			 {
				 this.maxDate.add(Calendar.DATE, (lastyearmask & 0x8000) == 0 ? 29:30);
				 lastyearmask = lastyearmask << 1;
			 }
		}
		else
		{
			Log.d(TAG,"your language code is:" + locale.getLanguage() + "; your country code is:" + locale.getCountry());
			throw new IllegalArgumentException("Unsupported Locale");
		}
			
		if(c.after(this.maxDate) || c.before(this.minDate))
		{
			throw new IllegalArgumentException();
		}
		this.compute();
		
	}
	/**
     * Set the {@code Calendar} fields of the instance.
     */
	public void setCalendar(Calendar c)
	{
		this.c = c;
		this.compute();
	}
	protected int GetYearInfo(int LunarYear, int Index) throws IllegalArgumentException {
        return yinfo[LunarYear - this.minDate.get(Calendar.YEAR)][Index];
	}
	/**
     * Gets the East Asian calendar string month value of the instance
     * @return the month value of the date.
     *
     */
	public String getMonthString()
	{
		Resources r = Resources.getSystem();
		if(this.fields[LEAPMONTH] == 0 || this.fields[MONTH] < this.fields[LEAPMONTH])
			return r.getString(sMonthsEastAisan[this.fields[MONTH]]);
		else if(this.fields[MONTH] == this.fields[LEAPMONTH])
			return r.getString(sMonthEastAisanLeap) + r.getString(sMonthsEastAisan[this.fields[MONTH] - 1]);
		else
			return r.getString(sMonthsEastAisan[this.fields[MONTH] - 1]);
	}
	/**
     * Gets the East Asian calendar string date value of the instance
     * @return the date value of the date.
     *
     */
	public String getDateString()
	{
		Resources r = Resources.getSystem();
		return r.getString(sDatesEastAisan[this.fields[DATE]]);
		
	}
	private void compute()
	{
		int daysfromspringfestival = 0;
		if(this.c.get(Calendar.YEAR) == this.maxDate.get(Calendar.YEAR) || this.c.get(Calendar.MONTH) - Calendar.JANUARY < this.GetYearInfo(this.c.get(Calendar.YEAR), 1) - 1 || (this.c.get(Calendar.MONTH) - Calendar.JANUARY == this.GetYearInfo(this.c.get(Calendar.YEAR), 1) - 1 && this.c.get(Calendar.DATE) < this.GetYearInfo(this.c.get(Calendar.YEAR), 2)))
		{
			this.fields[YEAR] = this.c.get(Calendar.YEAR) - 1;
			daysfromspringfestival = this.c.get(Calendar.DAY_OF_YEAR) + (new GregorianCalendar(this.fields[YEAR],Calendar.DECEMBER,31).get(Calendar.DAY_OF_YEAR) - new GregorianCalendar(this.fields[YEAR],this.GetYearInfo(this.fields[YEAR], 1) - 1 + Calendar.JANUARY,this.GetYearInfo(this.fields[YEAR], 2)).get(Calendar.DAY_OF_YEAR));
			
		}
		else
		{
			this.fields[YEAR] = this.c.get(Calendar.YEAR);
			daysfromspringfestival = this.c.get(Calendar.DAY_OF_YEAR) - new GregorianCalendar(this.c.get(Calendar.YEAR),this.GetYearInfo(this.c.get(Calendar.YEAR), 1) - 1 + Calendar.JANUARY,this.GetYearInfo(this.c.get(Calendar.YEAR), 2)).get(Calendar.DAY_OF_YEAR);
		}
		
		this.fields[LEAPMONTH] = this.GetYearInfo(this.fields[YEAR], 0);
		
		int yearmask = this.GetYearInfo(this.fields[YEAR], 3);
		int yearmonths = this.GetYearInfo(this.fields[YEAR], 0) == 0 ? 12 :13;
		
		this.fields[MONTH] = 0;
		while(daysfromspringfestival > 0 && this.fields[MONTH] < yearmonths)
		{
			int daysinmonth = (yearmask & 0x8000) == 0 ? 29:30;
			if(daysfromspringfestival >= daysinmonth)
			{
				this.fields[MONTH]++;
				daysfromspringfestival -= daysinmonth;
			}
			else
			{
				this.fields[DATE] = daysfromspringfestival;
				daysfromspringfestival = 0;
			}
			yearmask = yearmask << 1;
		}
		if(daysfromspringfestival > 0)
			throw new IllegalArgumentException("Unknown Error !!!!");
	}
}
