package com.quickdial.ussd

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.quickdial.ussd.data.DialerRepository
import com.quickdial.ussd.databinding.ActivityAddEditDialerBinding
import com.quickdial.ussd.model.DialerProfile
import com.quickdial.ussd.model.DialerType
import com.quickdial.ussd.model.ExtractDirection
import com.quickdial.ussd.model.ReplyStep
import com.quickdial.ussd.model.StepMode
import com.quickdial.ussd.util.UssdDialHelper
import com.quickdial.ussd.util.WordExtractor

class AddEditDialerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAddEditDialerBinding
    private lateinit var repository: DialerRepository
    private var editingProfile: DialerProfile? = null

    private val stepModeLabels = listOf(
        "Auto Reply (Number/Text)",
        "Auto Saved PIN (From Settings)",
        "Manual PIN / Reply Popup"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAddEditDialerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = DialerRepository(this)

        val (sim1Label, sim2Label) = UssdDialHelper.getSimCarrierLabels(this)
        binding.rbSim1.text = sim1Label
        binding.rbSim2.text = sim2Label

        val dialerId = intent.getStringExtra(EXTRA_DIALER_ID)
        if (dialerId != null) {
            editingProfile = repository.getDialerById(dialerId)
        }

        setupListeners()
        populateIfEditing()
    }

    private fun setupListeners() {
        binding.rgType.setOnCheckedChangeListener { _, checkedId ->
            binding.layoutStepsSection.visibility =
                if (checkedId == R.id.rbMultiStep) View.VISIBLE else View.GONE
            if (checkedId == R.id.rbMultiStep && binding.containerSteps.childCount == 0) {
                addStepRow(ReplyStep(StepMode.AUTO_TEXT, "1"))
            }
        }

        binding.btnAddStep.setOnClickListener {
            addStepRow(ReplyStep(StepMode.AUTO_TEXT, ""))
        }

        binding.switchExtractor.setOnCheckedChangeListener { _, isChecked ->
            binding.layoutExtractorFields.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        binding.btnTestExtract.setOnClickListener {
            val sample = binding.etTestSample.text.toString()
            val anchor = binding.etAnchorWord.text.toString()
            val dir = if (binding.rbAfter.isChecked) ExtractDirection.AFTER else ExtractDirection.BEFORE
            val count = binding.etWordCount.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 1
            val result = WordExtractor.extractWords(sample, anchor, dir, count)
            binding.tvTestResult.text = "Result: $result"
        }

        binding.btnSaveDialer.setOnClickListener {
            saveDialer()
        }
    }

    private fun populateIfEditing() {
        val profile = editingProfile ?: return
        binding.tvScreenTitle.text = "Edit Dialer"
        binding.etName.setText(profile.name)
        binding.etCode.setText(profile.code)

        when (profile.simSlot) {
            1 -> binding.rbSim1.isChecked = true
            2 -> binding.rbSim2.isChecked = true
            else -> binding.rbSimDefault.isChecked = true
        }
        binding.switchIncludeAutoAll.isChecked = profile.includeInAutoAll

        if (profile.type == DialerType.MULTI_STEP) {
            binding.rbMultiStep.isChecked = true
            binding.layoutStepsSection.visibility = View.VISIBLE
            binding.containerSteps.removeAllViews()
            profile.steps.forEach { addStepRow(it) }
        } else {
            binding.rbDirect.isChecked = true
            binding.layoutStepsSection.visibility = View.GONE
        }

        binding.switchExtractor.isChecked = profile.useExtractor
        binding.layoutExtractorFields.visibility = if (profile.useExtractor) View.VISIBLE else View.GONE
        binding.etAnchorWord.setText(profile.anchorWord)
        if (profile.extractDirection == ExtractDirection.AFTER) {
            binding.rbAfter.isChecked = true
        } else {
            binding.rbBefore.isChecked = true
        }
        binding.etWordCount.setText(profile.wordCount.toString())
    }

    private fun addStepRow(step: ReplyStep) {
        val row = LayoutInflater.from(this).inflate(R.layout.item_reply_step, binding.containerSteps, false)
        val spinner = row.findViewById<Spinner>(R.id.spinnerStepMode)
        val etVal = row.findViewById<EditText>(R.id.etStepValue)
        val btnRemove = row.findViewById<TextView>(R.id.btnRemoveStep)

        val spinnerAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, stepModeLabels)
        spinner.adapter = spinnerAdapter
        spinner.setSelection(step.mode.ordinal)
        etVal.setText(step.value)

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                etVal.visibility = if (pos == StepMode.AUTO_TEXT.ordinal) View.VISIBLE else View.GONE
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        btnRemove.setOnClickListener {
            binding.containerSteps.removeView(row)
            renumberSteps()
        }

        binding.containerSteps.addView(row)
        renumberSteps()
    }

    private fun renumberSteps() {
        for (i in 0 until binding.containerSteps.childCount) {
            val child = binding.containerSteps.getChildAt(i)
            child.findViewById<TextView>(R.id.tvStepLabel).text = "Reply #${i + 1}"
        }
    }

    private fun saveDialer() {
        val name = binding.etName.text.toString().trim()
        val code = binding.etCode.text.toString().trim()

        if (name.isEmpty() || code.isEmpty()) {
            Toast.makeText(this, "Enter both Dialer Name and USSD Code", Toast.LENGTH_SHORT).show()
            return
        }

        val simSlot = when {
            binding.rbSim1.isChecked -> 1
            binding.rbSim2.isChecked -> 2
            else -> 0
        }

        val type = if (binding.rbMultiStep.isChecked) DialerType.MULTI_STEP else DialerType.DIRECT
        val steps = mutableListOf<ReplyStep>()

        if (type == DialerType.MULTI_STEP) {
            for (i in 0 until binding.containerSteps.childCount) {
                val child = binding.containerSteps.getChildAt(i)
                val modeIdx = child.findViewById<Spinner>(R.id.spinnerStepMode).selectedItemPosition
                val mode = StepMode.entries.getOrElse(modeIdx) { StepMode.AUTO_TEXT }
                val value = child.findViewById<EditText>(R.id.etStepValue).text.toString().trim()
                if (mode == StepMode.AUTO_TEXT && value.isEmpty()) {
                    Toast.makeText(this, "Reply #${i + 1} cannot be empty", Toast.LENGTH_SHORT).show()
                    return
                }
                steps.add(ReplyStep(mode, value))
            }
        }

        val profile = editingProfile ?: DialerProfile()
        profile.name = name
        profile.code = code
        profile.simSlot = simSlot
        profile.includeInAutoAll = binding.switchIncludeAutoAll.isChecked
        profile.type = type
        profile.steps = steps
        profile.useExtractor = binding.switchExtractor.isChecked
        profile.anchorWord = binding.etAnchorWord.text.toString().trim()
        profile.extractDirection =
            if (binding.rbAfter.isChecked) ExtractDirection.AFTER else ExtractDirection.BEFORE
        profile.wordCount = binding.etWordCount.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 1

        repository.upsertDialer(profile)
        Toast.makeText(this, "Dialer Saved!", Toast.LENGTH_SHORT).show()
        finish()
    }

    companion object {
        const val EXTRA_DIALER_ID = "extra_dialer_id"
    }
}
